# AdTech Support Agent — Full Conversation Notes
> Date: 2026-06-06
> Project: `/Users/ashish.kanchan/eclipse-workspace/adtech-support-poc`

---

## Table of Contents
1. [Project Context](#1-project-context)
2. [AdTechToolDefinitions — 23 Tools](#2-adtechtooldefinitions--23-tools)
3. [AgentOrchestrator — Agentic Loop](#3-agentorchestrator--agentic-loop)
4. [Datastore Seed Process](#4-datastore-seed-process)
5. [How to Create KB Dataset](#5-how-to-create-kb-dataset)
6. [Source Conversion Scripts](#6-source-conversion-scripts)
7. [POC Project Created](#7-poc-project-created)
8. [CampaignApiClient — Mock Scenarios](#8-campaignapiclient--mock-scenarios)
9. [KB Documents (10 docs)](#9-kb-documents-10-docs)
10. [setup-kb.sh — What It Does](#10-setup-kbsh--what-it-does)
11. [GCP Execution Steps — Full Deploy](#11-gcp-execution-steps--full-deploy)
12. [Where Each Step Runs — Mac vs GCP](#12-where-each-step-runs--mac-vs-gcp)
13. [How gcloud Connects to Mac Terminal](#13-how-gcloud-connects-to-mac-terminal)
14. [Test Queries](#14-test-queries)
15. [GCP $300 Free Credit](#15-gcp-300-free-credit)
16. [Cleanup After POC — Remove Credit Card](#16-cleanup-after-poc--remove-credit-card)
17. [POC vs Production Comparison](#17-poc-vs-production-comparison)
18. [Key Files Reference](#18-key-files-reference)

---

## 1. Project Context

The user shared a complete AdTech Support Agent codebase. It is an **agentic AI system** where Gemini 1.5 Pro autonomously decides which tools to call, executes them in parallel, and reasons over results to diagnose AdTech support issues.

### Tech stack
- **Spring Boot 3.2 / Java 21**
- **Google Vertex AI (Gemini 1.5 Pro)** — function calling / agentic loop
- **Vertex AI Search (Discovery Engine)** — RAG knowledge base
- **Cloud SQL PostgreSQL** — ticket persistence
- **Google Cloud Pub/Sub** — async ticket processing
- **Cloud Run** — deployment target

### Original project files shared
```
Support Ticket Agent/
├── AdTechToolDefinitions.java          # 23 tool schemas Gemini can call
├── AgentOrchestrator.java              # Agentic loop — multi-round tool calling
├── VertexAIClient.java                 # Vertex AI Gemini wrapper
├── ToolExecutor.java                   # Routes Gemini tool calls to API clients
├── CampaignApiClient.java              # Campaign + KnowledgeBase API adapters
├── KnowledgeBaseClient.java            # Vertex AI Search wrapper
├── SupportController.java              # REST entry point + TicketService + PubSubProcessor
├── application.yml                     # GCP config, system prompt, agent settings
├── pom.xml                             # Maven dependencies
├── schema.sql                          # Cloud SQL schema (support_tickets, ticket_tools_used)
├── Dockerfile                          # eclipse-temurin:21-jre-alpine
├── setup-gcp.sh                        # Full GCP infra provisioning
├── seed-knowledge-base.sh              # Vertex AI Search datastore seeding
└── campaign_query_execution_flow.html  # Interactive step-by-step execution trace HTML
```

### What was missing from original project (not compilable as-is)
```
✗ SegmentApiClient.java
✗ CreativeApiClient.java
✗ PixelApiClient.java
✗ BrandSafetyApiClient.java
✗ DealApiClient.java
✗ FraudApiClient.java
✗ ReportingApiClient.java
✗ SupportAgentApplication.java   (main @SpringBootApplication class)
✗ AsyncConfig.java               (@Async thread pool configuration)
```

---

## 2. AdTechToolDefinitions — 23 Tools

Defines **23 tools** as `FunctionDeclaration` objects with JSON schemas. Gemini reads these schemas and autonomously decides which tools to call based on the user query.

| Category | Tools |
|---|---|
| Campaign | getCampaignStatus, getCampaignFrequencySettings, getHourlySpendCurve, getPacingSettings, getPerformanceMetrics |
| Audience | getSegmentStatus, getSegmentUploadLog |
| Creative | getCreativeStatus, getCreativeAsset |
| Pixel/Attribution | getPixelFireLog, getAttributionWindowSettings, getConversionMatchRate |
| Brand Safety | getBrandSafetySettings, getPlacementReport |
| PMP Deals | getDealStatus, getDealBidStream, getSeatMapping |
| IVT/Fraud | getClickLog, getIVTReport |
| Reporting | getDSPImpressionReport, getGAMReport, getDiscrepancyLog |
| Knowledge Base | searchKnowledgeBase |

Each tool declaration includes:
- `name` — function name Gemini calls
- `description` — tells Gemini WHEN to use this tool
- `parameters` — JSON schema of required/optional args

---

## 3. AgentOrchestrator — Agentic Loop

```
LOOP (max 6 rounds):
  1. Build contextual query
     → inject entity IDs (campaignId, dealId, pixelId etc.) from AgentContext
  2. Send conversation history + 23 tool schemas to Gemini
  3. If Gemini returns function_calls:
       → Execute ALL tool calls in PARALLEL via @Async CompletableFuture
       → Append Gemini's tool-call message to history
       → Append all tool results to history
       → Continue loop
  4. If Gemini returns text:
       → Return AgentResponse(answer, toolsUsed, toolRounds)
       → EXIT LOOP
  5. If max rounds hit:
       → Ask Gemini to summarise what it knows
       → Return best-effort answer
```

### Example execution — "My campaign is not delivering impressions"

```
Request:  POST /api/v1/support/query
Body:     { campaignId: "CMP-4491", query: "Why no impressions?" }

Round 1 (PARALLEL):
  getCampaignStatus("CMP-4491")
    → status=PAUSED, budget=$0, bid=$0.95 < floor=$1.20, audience=0

  searchKnowledgeBase("campaign not delivering impressions")
    → 3 KB articles: delivery checklist, budget exhaustion, bid floor guide

Round 2:
  getHourlySpendCurve("CMP-4491", days=3)
    → budget hit 08:03 AM, pacingMode=ASAP, pattern=front-loaded

Round 3: TEXT RESPONSE (loop exits)
  Gemini synthesises 4 root causes:
  1. Campaign PAUSED — resume manually
  2. Budget $0 exhausted at 08:03 AM — switch to EVEN pacing
  3. Bid $0.95 < floor $1.20 — raise bid by $0.25
  4. Audience size 0 — re-upload segment with SHA-256 hashes
```

### Key classes involved
| Class | Role |
|---|---|
| `AgentOrchestrator` | Drives the loop, manages conversation history |
| `VertexAIClient` | Sends request to Gemini, extracts function calls or text |
| `ToolExecutor` | `@Async` dispatcher — routes to API clients in parallel |
| `AdTechToolDefinitions` | Provides the 23 tool schemas |

---

## 4. Datastore Seed Process

`seed-knowledge-base.sh` performs 6 steps:

| Step | Action | Details |
|---|---|---|
| 1 | Create datastore | POST to Discovery Engine API → creates `adtech-kb`. 409 = already exists, safe. |
| 2 | Wait 30s | GCP needs provisioning time before documents can be imported |
| 3 | Upload to GCS | Creates `gs://{project}-kb-docs` bucket, uploads JSON docs |
| 4 | Import to Vertex AI Search | Triggers chunking → embedding (text-embedding-004) → ScaNN index |
| 5 | Poll operation | Checks every 30s until `done: true`. Takes 2–10 min for small datasets |
| 6 | Test search | Fires test query, verifies results returned |

### Document JSON format
```json
{
  "id": "doc-001",
  "structData": {
    "title": "Campaign delivery eligibility checklist",
    "category": "campaign",
    "content": "Full article text — THIS is what gets embedded and searched",
    "link": "https://support.adtech.internal/delivery-checklist"
  }
}
```

### What Vertex AI Search does automatically
```
Your JSON doc
    ↓
Chunking        — splits content into overlapping 512-token passages
    ↓
Embedding       — text-embedding-004 converts each chunk to 768-dim vector
    ↓
ScaNN index     — approximate nearest-neighbour index for sub-50ms queries
    ↓
Ready to search — hybrid semantic + keyword ranking
```

### What KnowledgeBaseClient returns to Gemini
```json
{
  "query":   "campaign not delivering impressions",
  "count":   3,
  "summary": "AI-generated grounded answer with citations",
  "results": [
    { "id": "doc-001", "title": "...", "snippet": "...", "link": "..." }
  ]
}
```

---

## 5. How to Create KB Dataset

### Content quality rules
| Rule | Why |
|---|---|
| Use exact API field names | Gemini cross-references KB text with tool result JSON keys |
| Include error codes verbatim | Support queries often quote exact codes |
| State thresholds as numbers | Enables Gemini to flag when live data crosses threshold |
| Number the fix steps | Gemini re-uses numbered lists in final response |
| One topic per document | Cleaner chunking, higher retrieval precision |
| Minimum 150 words per doc | Short docs don't chunk well |

### Bad vs Good content example
```
BAD (thin — poor search hits):
  "Contact support if your campaign is not delivering."

GOOD (rich — strong search hits):
  "Zero impressions checklist:
   1. status must be ACTIVE not PAUSED or ENDED.
   2. budgetRemaining must be > $0.
   3. currentBid must be >= bidFloor.
   4. audienceSize must be >= 1000.
   5. At least 1 creative in APPROVED state must be attached.
   Fix: raise bid above floor by $0.25 minimum."
```

### Recommended document volume
| Volume | Search quality | When |
|---|---|---|
| 5–20 docs | Low | MVP / proof of concept |
| 20–80 docs | Good | Production launch |
| 80–500 docs | Excellent | Mature support |
| 500+ docs | Best | Enterprise |

### Content sources (best to worst)
1. **Resolved tickets** — real questions + validated answers, highest quality
2. **Zendesk / Freshdesk** — Help Center API export
3. **Confluence** — REST API → HTML → strip tags → JSON
4. **Notion** — export as Markdown → convert → JSON
5. **Written from scratch** — using API field names and error codes

---

## 6. Source Conversion Scripts

### Universal Python converter
```python
#!/usr/bin/env python3
import json, re, os, glob

def strip_html(text):
    text = re.sub(r'<[^>]+>', ' ', text)
    return re.sub(r'\s+', ' ', text).strip()

def to_kb_doc(doc_id, title, content, category="general", link=""):
    return {
        "id": doc_id,
        "structData": {
            "title":    title.strip(),
            "category": category,
            "content":  strip_html(content),
            "link":     link
        }
    }

# Zendesk export
def from_zendesk(path):
    data = json.load(open(path))
    return [
        to_kb_doc(
            doc_id   = f"zd-{a['id']}",
            title    = a['title'],
            content  = a['body'],
            category = a.get('section', {}).get('name', 'general').lower(),
            link     = a.get('html_url', '')
        )
        for a in data.get('articles', [])
        if not a.get('draft')
    ]

# Write JSONL bulk file
def write_jsonl(docs, outfile):
    with open(outfile, 'w') as f:
        for d in docs:
            f.write(json.dumps(d) + '\n')
    print(f"Wrote {len(docs)} documents to {outfile}")
```

### Zendesk export via API
```bash
curl "https://yourcompany.zendesk.com/api/v2/help_center/articles.json?per_page=100" \
  -u "your@email.com/token:YOUR_API_TOKEN" \
  -o zendesk_export.json
```

### JSONL bulk format (for 100+ docs)
```jsonl
{"id":"doc-001","structData":{"title":"Campaign delivery checklist","content":"..."}}
{"id":"doc-002","structData":{"title":"Bid floor guide","content":"..."}}
{"id":"doc-003","structData":{"title":"Budget exhaustion","content":"..."}}
```

---

## 7. POC Project Created

**Location:** `/Users/ashish.kanchan/eclipse-workspace/adtech-support-poc/`

### POC design decisions vs original project
| Aspect | Original | POC |
|---|---|---|
| Database | Cloud SQL PostgreSQL | **H2 in-memory** |
| Async processing | Pub/Sub | **Removed — sync only** |
| API clients | Real WebClient calls | **Hardcoded mock JSON** |
| Secrets | Secret Manager | **Env vars** |
| Gemini | Real | **Real** |
| Vertex AI Search | Real | **Real** |

### Complete project structure
```
adtech-support-poc/
├── pom.xml                              # Spring Boot 3.2, H2, Vertex AI, Lombok
├── Dockerfile                           # eclipse-temurin:21-jre-alpine
├── cloudbuild.yaml                      # Build entirely on GCP (no Java needed locally)
├── setup-kb.sh                          # One-shot KB datastore setup script
├── CONVERSATION.md                      # This file
├── kb-docs/                             # 10 KB documents
│   ├── doc-001-campaign-delivery-checklist.json
│   ├── doc-002-bid-floor-guide.json
│   ├── doc-003-budget-exhaustion.json
│   ├── doc-004-audience-segment-upload.json
│   ├── doc-005-pmp-deal-zero-bids.json
│   ├── doc-006-pixel-attribution-itp.json
│   ├── doc-007-creative-disapproved.json
│   ├── doc-008-frequency-cap.json
│   ├── doc-009-ivt-fraud.json
│   └── doc-010-dsp-gam-discrepancy.json
└── src/main/
    ├── resources/
    │   └── application.yml              # H2 DB, Vertex AI config via env vars
    └── java/com/adtech/agent/
        ├── SupportAgentApplication.java # @SpringBootApplication + @EnableAsync
        ├── config/
        │   └── AsyncConfig.java         # ThreadPoolTaskExecutor for @Async
        ├── api/
        │   └── SupportController.java   # POST /api/v1/support/query
        ├── orchestrator/
        │   └── AgentOrchestrator.java   # Agentic loop
        ├── vertex/
        │   ├── VertexAIClient.java      # Gemini 1.5 Pro wrapper
        │   └── AdTechToolDefinitions.java # 23 tool schemas
        ├── tools/
        │   └── ToolExecutor.java        # @Async tool call dispatcher
        ├── apis/
        │   ├── CampaignApiClient.java   # MOCK — 3 scenarios by campaignId suffix
        │   ├── SegmentApiClient.java    # MOCK — segment status + upload log
        │   ├── CreativeApiClient.java   # MOCK — creative review status
        │   ├── PixelApiClient.java      # MOCK — pixel fire log + match rate
        │   ├── BrandSafetyApiClient.java # MOCK — brand safety + placement
        │   ├── DealApiClient.java       # MOCK — PMP deal + seat mapping
        │   ├── FraudApiClient.java      # MOCK — click log + IVT report
        │   ├── ReportingApiClient.java  # MOCK — DSP + GAM discrepancy
        │   └── KnowledgeBaseClient.java # REAL — Vertex AI Search
        └── ticket/
            └── TicketService.java       # JPA entity + H2 repository
```

---

## 8. CampaignApiClient — Mock Scenarios

### Scenario routing by campaignId suffix

| campaignId ends in | e.g. | Scenario | Issues |
|---|---|---|---|
| `1` | CMP-4491 | PAUSED + budget $0 + bid < floor + audience 0 | 4 root causes |
| `2` | CMP-4492 | ACTIVE + healthy budget + good bid | No issues |
| `3` | CMP-4493 | ACTIVE + bid below floor only | 1 issue |
| other | CMP-9999 | PAUSED + budget $0 | Default bad state |

### 5 methods
| Method | Returns | Used for |
|---|---|---|
| `getCampaignStatus(id)` | status, budgetRemaining, bidFloor, currentBid, audienceSize, flightDates | Delivery diagnosis |
| `getFrequencySettings(id)` | campaignLevelCap, lineItemCap, effectiveMaxPerUser | Frequency problem |
| `getHourlySpendCurve(id, days)` | 3-day spend data, pacingMode, budgetHitTime | Pacing diagnosis |
| `getPacingSettings(id)` | pacingMode=ASAP, recommendation=EVEN | Pacing fix |
| `getPerformanceMetrics(id, range)` | CTR, ROAS, CPC, conversions, impressions | Historical context |

---

## 9. KB Documents (10 docs)

| # | File | Topic | Key API fields referenced |
|---|---|---|---|
| 1 | doc-001 | Campaign delivery checklist | status, budgetRemaining, bidFloor, audienceSize, flightEnd |
| 2 | doc-002 | Bid floor guide | currentBid, bidFloor, platform fees, effective bid |
| 3 | doc-003 | Budget exhaustion | ASAP/EVEN/AHEAD pacing, budgetHitTime, dailyBudget |
| 4 | doc-004 | Segment upload failures | SHA-256 vs MD5, 64-char hex, audienceSize >= 1000 |
| 5 | doc-005 | PMP deal zero bids | buyerSeatIdOnDeal, dspRegisteredSeatId, seat mismatch |
| 6 | doc-006 | Pixel attribution + ITP | cookieMatchRate < 20%, safariFraction, server-side fix |
| 7 | doc-007 | Creative disapproved | POLICY_VIOLATION, LANDING_PAGE_NOT_ACCESSIBLE, resubmit |
| 8 | doc-008 | Frequency caps | campaignLevelCap + lineItemCap additive, crossDevice |
| 9 | doc-009 | IVT / click fraud | sivtRate > 5%, givtRate > 3%, burst click patterns |
| 10 | doc-010 | DSP vs GAM discrepancy | < 10% acceptable, timing differences, reconciliation |

---

## 10. setup-kb.sh — What It Does

Run **once** before deploying the Spring Boot app.

```bash
cd /Users/ashish.kanchan/eclipse-workspace/adtech-support-poc
export PROJECT_ID=your-gcp-project-id
./setup-kb.sh
```

### Internal steps
```
Step 1 → Create Vertex AI Search datastore 'adtech-kb'
          POST discoveryengine.googleapis.com/v1/projects/.../dataStores
          409 = already exists = safe to re-run

Step 2 → Wait 30s for provisioning

Step 3 → Create GCS bucket: gs://{PROJECT_ID}-kb-docs
          Upload all 10 JSON docs from kb-docs/ folder

Step 4 → Import docs into Vertex AI Search
          FULL reconciliation mode — replaces all existing docs
          Returns operation name to poll

Step 5 → Poll operation every 30s (max 10 min)
          Until done: true

Step 6 → Run 6 test searches to verify
          ✓ 'campaign not delivering impressions'
          ✓ 'bid below floor price'
          ✓ 'budget exhausted early morning'
          ✓ 'audience segment upload SHA-256 error'
          ✓ 'PMP deal zero bid requests'
          ✓ 'pixel fires but conversions not attributed'
```

### To add more documents later
```bash
# Add your new JSON to kb-docs/
cp my-new-doc.json kb-docs/

# Re-run setup (FULL mode replaces all docs)
./setup-kb.sh
```

---

## 11. GCP Execution Steps — Full Deploy

### Prerequisites on your Mac
```bash
# Install gcloud CLI
brew install --cask google-cloud-sdk

# Verify
gcloud version   # must show 470+
```

### Step-by-step commands
```bash
# ── 1. Authenticate ──────────────────────────────────────────────
gcloud auth login
gcloud auth application-default login

# ── 2. Create project ────────────────────────────────────────────
gcloud projects create adtech-support-poc --name="AdTech Support POC"
gcloud config set project adtech-support-poc

# ── 3. Link billing ──────────────────────────────────────────────
gcloud billing accounts list
# Note the ACCOUNT_ID from output
gcloud billing projects link adtech-support-poc \
  --billing-account=YOUR_BILLING_ACCOUNT_ID

# ── 4. Enable APIs ───────────────────────────────────────────────
gcloud services enable \
  aiplatform.googleapis.com \
  discoveryengine.googleapis.com \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  artifactregistry.googleapis.com \
  storage.googleapis.com

# ── 5. Setup KB datastore ────────────────────────────────────────
cd /Users/ashish.kanchan/eclipse-workspace/adtech-support-poc
export PROJECT_ID=adtech-support-poc
chmod +x setup-kb.sh
./setup-kb.sh
# Takes ~10 minutes for indexing

# ── 6. Build JAR (Option A — local Maven) ────────────────────────
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
mvn clean package -DskipTests
# Output: target/adtech-support-poc-1.0.0.jar

# ── 6. Build JAR (Option B — entirely on GCP, no Java needed) ────
# Uses cloudbuild.yaml — Maven runs on Cloud Build server
# (skip mvn package above, go straight to builds submit)

# ── 7. Build Docker image via Cloud Build ────────────────────────
gcloud builds submit \
  --tag gcr.io/$PROJECT_ID/adtech-support-poc:latest \
  --timeout=15m \
  .
# ~3-5 minutes, builds on GCP, no Docker needed locally

# ── 8. Deploy to Cloud Run ───────────────────────────────────────
gcloud run deploy adtech-support-poc \
  --image gcr.io/$PROJECT_ID/adtech-support-poc:latest \
  --platform managed \
  --region us-central1 \
  --memory 1Gi \
  --cpu 1 \
  --min-instances 0 \
  --max-instances 2 \
  --allow-unauthenticated \
  --set-env-vars PROJECT_ID=$PROJECT_ID,KB_DATASTORE_ID=adtech-kb

# ── 9. Get live URL ──────────────────────────────────────────────
gcloud run services describe adtech-support-poc \
  --region us-central1 \
  --format "value(status.url)"
```

### Total time: ~25 minutes
| Step | Time |
|---|---|
| Account + billing setup | 5 min |
| Enable APIs | 2 min |
| setup-kb.sh (indexing wait) | 10 min |
| mvn package | 2 min |
| gcloud builds submit | 3–5 min |
| gcloud run deploy | 2 min |

---

## 12. Where Each Step Runs — Mac vs GCP

### Visual flow diagram
```
YOUR MAC                          GCP CLOUD
─────────────────                 ──────────────────────────────────
gcloud CLI
  │
  ├── auth login         ──────→  Google OAuth
  │
  ├── services enable    ──────→  Enable Vertex AI, Cloud Run APIs
  │
  ├── setup-kb.sh        ──────→  Creates:
  │     (REST calls)               ├── Vertex AI Search datastore
  │                                ├── GCS bucket
  │                                └── Uploads + indexes 10 docs
  │
  ├── mvn package
  │   (runs LOCALLY)
  │   → produces JAR on your Mac
  │
  ├── builds submit      ──────→  Cloud Build:
  │   (uploads JAR)                ├── Receives your code + JAR
  │                                ├── Builds Docker image
  │                                └── Pushes to gcr.io
  │
  ├── run deploy         ──────→  Cloud Run:
  │                                └── Runs Spring Boot app 24/7
  │
  └── curl test          ──────→  Hits live Cloud Run URL
                                   └── Gemini processes query
                                   └── Returns answer to your Mac
```

### Summary table
| Step | Runs On |
|---|---|
| `gcloud auth login` | Your Mac |
| `gcloud services enable` | GCP (remote command) |
| `./setup-kb.sh` | Mac sends REST calls → GCP creates resources |
| `mvn clean package` | **Your Mac only** |
| `gcloud builds submit` | **GCP Cloud Build** |
| Spring Boot app (runtime) | **GCP Cloud Run** |
| `curl` test commands | Your Mac → hits GCP URL |

### What your Mac needs
```
Your Mac needs:          Your Mac does NOT need:
✓ gcloud CLI             ✗ Java 21 (if using cloudbuild.yaml)
✓ Source code files      ✗ Maven  (if using cloudbuild.yaml)
✓ Internet connection    ✗ Docker
                         ✗ Any running servers
```

---

## 13. How gcloud Connects to Mac Terminal

### Step 1 — Install gcloud CLI
```bash
# Option A — Homebrew (recommended)
brew install --cask google-cloud-sdk

# Option B — Direct download (Apple Silicon)
curl -O https://dl.google.com/dl/cloudsdk/channels/rapid/downloads/google-cloud-cli-darwin-arm.tar.gz
tar -xf google-cloud-cli-darwin-arm.tar.gz
./google-cloud-sdk/install.sh

# Verify
gcloud version
```

### Step 2 — Login
```bash
# Login to your Google account (opens browser)
gcloud auth login

# Set Application Default Credentials (for Spring Boot app)
gcloud auth application-default login
```

### Step 3 — Set project
```bash
gcloud projects create adtech-support-poc
gcloud config set project adtech-support-poc
```

### Step 4 — Verify connected
```bash
gcloud auth list
# Shows: * your@gmail.com (active)

gcloud config list
# Shows:
# [core]
# account = your@gmail.com
# project = adtech-support-poc
```

---

## 14. Test Queries

```bash
# Get service URL
SERVICE_URL=$(gcloud run services describe adtech-support-poc \
  --region us-central1 --format "value(status.url)")

# ── Test 1 — Campaign not delivering (all 4 issues) ──────────────
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "My campaign is not delivering any impressions, please help",
    "advertiserId": "ADV-8821",
    "campaignId": "CMP-4491",
    "accountTier": "ENTERPRISE"
  }' | python3 -m json.tool

# ── Test 2 — Healthy campaign (no issues) ────────────────────────
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "Why is my campaign not delivering?",
    "campaignId": "CMP-4492"
  }' | python3 -m json.tool

# ── Test 3 — Bid below floor only ────────────────────────────────
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "Campaign is active but getting zero impressions",
    "campaignId": "CMP-4493"
  }' | python3 -m json.tool

# ── Test 4 — PMP deal zero bid requests ──────────────────────────
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "My PMP deal is receiving zero bid requests from the SSP",
    "advertiserId": "ADV-8821",
    "dealId": "DEAL-7723"
  }' | python3 -m json.tool

# ── Test 5 — Pixel not attributing conversions ───────────────────
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "Conversion pixel is firing but no conversions showing in reports",
    "advertiserId": "ADV-8821",
    "pixelId": "PIX-3301",
    "campaignId": "CMP-4492"
  }' | python3 -m json.tool

# ── Health check ─────────────────────────────────────────────────
curl "$SERVICE_URL/api/v1/support/health-check"
curl "$SERVICE_URL/actuator/health"
```

---

## 15. GCP $300 Free Credit

### What you get
- **$300 credit** for new GCP accounts
- Valid for **90 days**
- Requires credit card for identity verification only
- GCP **does NOT auto-charge** when credit runs out — account pauses

### Estimated POC cost
| Service | Usage | Cost |
|---|---|---|
| Vertex AI Gemini 1.5 Pro | ~500 test queries × 4K tokens | ~$8–15 |
| Vertex AI Search | ~1000 search queries | ~$2 |
| Cloud Run | 1 instance, light traffic | ~$0–2 |
| GCS | 10 docs (~50KB) | $0.00 |
| Cloud Build | 2–3 builds (~3 min each) | $0.00 (free tier) |
| Cloud SQL | Not used in POC | $0.00 |
| Pub/Sub | Not used in POC | $0.00 |
| **Total** | | **~$10–20** |

> `--min-instances 0` on Cloud Run = $0 when idle (scales to zero)

### Set budget alert
```bash
gcloud billing budgets create \
  --billing-account=YOUR_BILLING_ACCOUNT_ID \
  --display-name="AdTech POC Budget" \
  --budget-amount=50USD \
  --threshold-rule=percent=0.5 \
  --threshold-rule=percent=0.9
# Alerts at $25 and $45 spent
```

---

## 16. Cleanup After POC — Remove Credit Card

### Safe cleanup order
```bash
# Step 1 — Delete the GCP project (stops ALL billing immediately)
gcloud projects delete adtech-support-poc

# Step 2 — Wait 24 hours for final usage to be processed

# Step 3 — Go to billing console
open https://console.cloud.google.com/billing

# Step 4 — Cancel billing account
# Billing → Account Management → Cancel Billing Account
# → Credit card is removed
```

### Key facts
| Question | Answer |
|---|---|
| Will I be charged after $300 runs out? | **No** — account pauses, never auto-charges |
| Can I remove card while credit is active? | Yes — but remaining credit is forfeited |
| Data deleted when project deleted? | Permanently after 30 days |
| Can deleted project be restored? | Yes, within 30 days |
| Can I browse GCP console without card? | Yes — card only needed for billing-linked projects |

---

## 17. POC vs Production Comparison

| Aspect | POC | Production |
|---|---|---|
| Gemini 1.5 Pro | **Real** | Real |
| Vertex AI Search KB | **Real** | Real |
| Campaign API | Mock hardcoded JSON | Real WebClient → internal DSP API |
| Segment API | Mock hardcoded JSON | Real WebClient → internal API |
| Creative API | Mock hardcoded JSON | Real WebClient → internal API |
| Pixel API | Mock hardcoded JSON | Real WebClient → internal API |
| Brand Safety API | Mock hardcoded JSON | Real IAS/DoubleVerify API |
| Deal API | Mock hardcoded JSON | Real SSP/DSP API |
| Fraud API | Mock hardcoded JSON | Real IAS/DoubleVerify API |
| Reporting API | Mock hardcoded JSON | Real GAM API |
| Database | H2 in-memory | Cloud SQL PostgreSQL |
| Async processing | Removed (sync only) | Pub/Sub + background processor |
| Secrets | Env vars | GCP Secret Manager |
| Auth | `--allow-unauthenticated` | Cloud IAM / API keys |
| Min instances | 0 (scale to zero) | 1+ (always warm) |

### To go from POC to production
1. Replace each mock `return Map.of(...)` in API clients with `WebClient.get()` calls
2. Add Cloud SQL datasource (remove H2)
3. Add Pub/Sub topics and PubSubTicketProcessor
4. Move secrets to Secret Manager
5. Add IAM authentication to Cloud Run
6. Set `--min-instances 1`

---

## 18. Key Files Reference

| File | Location | Purpose |
|---|---|---|
| `setup-kb.sh` | project root | Create + seed Vertex AI Search datastore — run once |
| `kb-docs/*.json` | `kb-docs/` | 10 KB documents for Gemini to search |
| `CONVERSATION.md` | project root | This complete conversation notes file |
| `SupportAgentApplication.java` | `agent/` | Spring Boot entry point + @EnableAsync |
| `AsyncConfig.java` | `agent/config/` | Thread pool for parallel tool execution |
| `SupportController.java` | `agent/api/` | REST endpoint POST /api/v1/support/query |
| `AgentOrchestrator.java` | `agent/orchestrator/` | Agentic loop — max 6 tool rounds |
| `VertexAIClient.java` | `agent/vertex/` | Real Gemini 1.5 Pro API calls |
| `AdTechToolDefinitions.java` | `agent/vertex/` | 23 function declarations for Gemini |
| `ToolExecutor.java` | `agent/tools/` | @Async dispatcher for 23 tool calls |
| `CampaignApiClient.java` | `agent/apis/` | Mock — 3 scenarios by campaignId suffix |
| `KnowledgeBaseClient.java` | `agent/apis/` | REAL Vertex AI Search — not mocked |
| `TicketService.java` | `agent/ticket/` | JPA entity + H2 in-memory repository |
| `application.yml` | `resources/` | Set PROJECT_ID + KB_DATASTORE_ID env vars |
| `pom.xml` | project root | Spring Boot 3.2, H2, Vertex AI deps |
| `Dockerfile` | project root | eclipse-temurin:21-jre-alpine |
