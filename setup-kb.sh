#!/bin/bash
# =============================================================================
# setup-kb.sh — Create and seed the Vertex AI Search datastore for the POC
#
# Run this ONCE before deploying the Spring Boot app.
# The app's KnowledgeBaseClient.java will query this datastore at runtime.
#
# What this script does:
#   1. Creates the Vertex AI Search datastore  (adtech-kb)
#   2. Creates a GCS bucket to hold KB documents
#   3. Uploads all 10 JSON documents from kb-docs/ to GCS
#   4. Imports and indexes the documents into Vertex AI Search
#   5. Polls until indexing is complete
#   6. Runs a test search to verify it's working
#
# Usage:
#   chmod +x setup-kb.sh
#   export PROJECT_ID=your-gcp-project-id
#   ./setup-kb.sh
# =============================================================================
set -e

# ── Configuration ─────────────────────────────────────────────────────────────
PROJECT_ID="${PROJECT_ID:?ERROR: Set PROJECT_ID env var first. e.g. export PROJECT_ID=adtech-support-poc}"
LOCATION="global"
COLLECTION="default_collection"
DATASTORE_ID="adtech-kb"
BUCKET="gs://${PROJECT_ID}-kb-docs"
BASE_URL="https://discoveryengine.googleapis.com/v1"
DATASTORE_PATH="projects/${PROJECT_ID}/locations/${LOCATION}/collections/${COLLECTION}/dataStores/${DATASTORE_ID}"

# Script must be run from the project root (where kb-docs/ folder lives)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KB_DOCS_DIR="${SCRIPT_DIR}/kb-docs"

if [ ! -d "$KB_DOCS_DIR" ]; then
  echo "ERROR: kb-docs/ folder not found at $KB_DOCS_DIR"
  echo "Run this script from the adtech-support-poc project root."
  exit 1
fi

echo ""
echo "============================================================"
echo " AdTech Support POC — Knowledge Base Setup"
echo "============================================================"
echo " Project  : $PROJECT_ID"
echo " Datastore: $DATASTORE_ID"
echo " Bucket   : $BUCKET"
echo " Docs dir : $KB_DOCS_DIR"
echo "============================================================"
echo ""

# ── Get auth token ────────────────────────────────────────────────────────────
echo "==> Authenticating..."
TOKEN=$(gcloud auth print-access-token)
if [ -z "$TOKEN" ]; then
  echo "ERROR: Could not get access token. Run: gcloud auth login"
  exit 1
fi
echo "    Auth OK"

# ── Step 1: Create datastore ──────────────────────────────────────────────────
echo ""
echo "==> Step 1: Creating Vertex AI Search datastore '$DATASTORE_ID'..."

HTTP_STATUS=$(curl -s -o /tmp/ds_response.json -w "%{http_code}" \
  -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -H "x-goog-user-project: ${PROJECT_ID}" \
  "${BASE_URL}/projects/${PROJECT_ID}/locations/${LOCATION}/collections/${COLLECTION}/dataStores?dataStoreId=${DATASTORE_ID}" \
  -d '{
    "displayName": "AdTech Support Knowledge Base",
    "industryVertical": "GENERIC",
    "contentConfig": "CONTENT_REQUIRED",
    "solutionTypes": ["SOLUTION_TYPE_SEARCH"]
  }')

if [ "$HTTP_STATUS" = "200" ] || [ "$HTTP_STATUS" = "409" ]; then
  echo "    Datastore ready (HTTP $HTTP_STATUS)"
else
  echo "ERROR: Datastore creation failed (HTTP $HTTP_STATUS)"
  cat /tmp/ds_response.json
  exit 1
fi

# ── Step 2: Wait for provisioning ────────────────────────────────────────────
echo ""
echo "==> Step 2: Waiting 30s for datastore to provision..."
sleep 30
echo "    Done waiting"

# ── Step 3: Create GCS bucket + upload docs ───────────────────────────────────
echo ""
echo "==> Step 3: Creating GCS bucket and uploading KB documents..."

# Create bucket (ignore error if already exists)
gsutil mb -p "$PROJECT_ID" "$BUCKET" 2>/dev/null || echo "    Bucket already exists — skipping creation"

# Count documents
DOC_COUNT=$(ls "${KB_DOCS_DIR}"/*.json 2>/dev/null | wc -l | tr -d ' ')
echo "    Found $DOC_COUNT documents in kb-docs/"

# Upload all JSON files to GCS
gsutil -m cp "${KB_DOCS_DIR}"/*.json "${BUCKET}/"
echo "    Uploaded $DOC_COUNT documents to $BUCKET"

# List what was uploaded
echo ""
echo "    Documents uploaded:"
gsutil ls "$BUCKET" | while read f; do
  echo "      $f"
done

# ── Step 4: Import documents into Vertex AI Search ────────────────────────────
echo ""
echo "==> Step 4: Importing documents into Vertex AI Search..."
echo "    This triggers chunking, embedding, and index construction."

# Refresh token (it may have expired during the wait)
TOKEN=$(gcloud auth print-access-token)

IMPORT_RESPONSE=$(curl -s \
  -X POST \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -H "x-goog-user-project: ${PROJECT_ID}" \
  "${BASE_URL}/${DATASTORE_PATH}/branches/default_branch/documents:import" \
  -d "{
    \"gcsSource\": {
      \"inputUris\": [\"${BUCKET}/*.json\"],
      \"dataSchema\": \"document\"
    },
    \"reconciliationMode\": \"FULL\"
  }")

# Extract operation name
OPERATION_NAME=$(echo "$IMPORT_RESPONSE" | python3 -c \
  "import sys, json; print(json.load(sys.stdin).get('name', ''))" 2>/dev/null)

if [ -z "$OPERATION_NAME" ]; then
  echo "ERROR: Import failed. Response:"
  echo "$IMPORT_RESPONSE"
  exit 1
fi

echo "    Import operation started: $OPERATION_NAME"

# ── Step 5: Poll until indexing completes ─────────────────────────────────────
echo ""
echo "==> Step 5: Waiting for indexing to complete (checks every 30s, max 10 min)..."

MAX_WAIT=600
ELAPSED=0

while [ $ELAPSED -lt $MAX_WAIT ]; do
  TOKEN=$(gcloud auth print-access-token)  # refresh token each poll

  OPERATION_STATUS=$(curl -s \
    -H "Authorization: Bearer $TOKEN" \
    -H "x-goog-user-project: ${PROJECT_ID}" \
    "${BASE_URL}/${OPERATION_NAME}")

  DONE=$(echo "$OPERATION_STATUS" | python3 -c \
    "import sys, json; print(json.load(sys.stdin).get('done', False))" 2>/dev/null)

  if [ "$DONE" = "True" ]; then
    echo "    Indexing complete! ($ELAPSED seconds elapsed)"

    # Check for errors in the operation response
    ERROR=$(echo "$OPERATION_STATUS" | python3 -c \
      "import sys, json; d=json.load(sys.stdin); print(d.get('error', {}).get('message', ''))" 2>/dev/null)
    if [ -n "$ERROR" ]; then
      echo "    WARNING: Operation completed with error: $ERROR"
    fi
    break
  fi

  echo "    Still indexing... (${ELAPSED}s / ${MAX_WAIT}s)"
  sleep 30
  ELAPSED=$((ELAPSED + 30))
done

if [ $ELAPSED -ge $MAX_WAIT ]; then
  echo "WARNING: Timed out after ${MAX_WAIT}s. Indexing may still be in progress."
  echo "Check status manually: gcloud alpha discovery-engine datastores list --project=$PROJECT_ID"
fi

# ── Step 6: Verify with test searches ────────────────────────────────────────
echo ""
echo "==> Step 6: Running verification searches..."

TOKEN=$(gcloud auth print-access-token)

run_test_search() {
  local QUERY="$1"
  local EXPECTED_DOC="$2"

  RESPONSE=$(curl -s \
    -X POST \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json" \
    -H "x-goog-user-project: ${PROJECT_ID}" \
    "${BASE_URL}/${DATASTORE_PATH}/servingConfigs/default_search:search" \
    -d "{\"query\": \"${QUERY}\", \"pageSize\": 1}")

  RESULT_COUNT=$(echo "$RESPONSE" | python3 -c \
    "import sys, json; print(len(json.load(sys.stdin).get('results', [])))" 2>/dev/null)

  TOP_TITLE=$(echo "$RESPONSE" | python3 -c "
import sys, json
data = json.load(sys.stdin)
results = data.get('results', [])
if results:
    doc = results[0].get('document', {})
    struct = doc.get('derivedStructData', {})
    title_field = struct.get('title', {})
    if isinstance(title_field, dict):
        print(title_field.get('stringValue', 'N/A'))
    else:
        print(title_field or 'N/A')
else:
    print('NO RESULTS')
" 2>/dev/null)

  if [ "$RESULT_COUNT" -gt "0" ] 2>/dev/null; then
    echo "    ✓ '$QUERY'"
    echo "      → Top result: $TOP_TITLE"
  else
    echo "    ✗ '$QUERY' — no results (docs may still be indexing)"
  fi
}

run_test_search "campaign not delivering impressions" "doc-001"
run_test_search "bid below floor price" "doc-002"
run_test_search "budget exhausted early morning" "doc-003"
run_test_search "audience segment upload SHA-256 error" "doc-004"
run_test_search "PMP deal zero bid requests" "doc-005"
run_test_search "pixel fires but conversions not attributed" "doc-006"

# ── Summary ───────────────────────────────────────────────────────────────────
echo ""
echo "============================================================"
echo " Knowledge Base Setup Complete"
echo "============================================================"
echo ""
echo "  Datastore ID  : $DATASTORE_ID"
echo "  GCS Bucket    : $BUCKET"
echo "  Documents     : $DOC_COUNT indexed"
echo ""
echo "  application.yml env vars needed:"
echo "    PROJECT_ID=$PROJECT_ID"
echo "    KB_DATASTORE_ID=$DATASTORE_ID"
echo ""
echo "  To add more documents later:"
echo "    1. Add JSON files to kb-docs/"
echo "    2. gsutil cp kb-docs/new-doc.json $BUCKET/"
echo "    3. Re-run this script (uses FULL mode — replaces all)"
echo ""
echo "  To query the datastore directly:"
echo "    TOKEN=\$(gcloud auth print-access-token)"
echo "    curl -X POST -H \"Authorization: Bearer \$TOKEN\" \\"
echo "      -H \"Content-Type: application/json\" \\"
echo "      \"${BASE_URL}/${DATASTORE_PATH}/servingConfigs/default_search:search\" \\"
echo "      -d '{\"query\": \"your question here\", \"pageSize\": 3}'"
echo "============================================================"
