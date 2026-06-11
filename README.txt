/Users/ashish.kanchan/.config/gcloud/application_default_credentials.json   --- kanchan.ashish@gmail.com

gcloud auth login
gcloud auth application-default login

gcloud config list
gcloud billing accounts list



Build --Submit build to Cloud Build
 
export PROJECT_ID=$(gcloud config get project)

gcloud builds submit \
  --config cloudbuild.yaml \
  --timeout=20m \

 — Deploy to Cloud Run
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



 
Compltete Stop GCP for zero billing
gcloud run services update adtech-support-poc \
  --region us-central1 \
  --min-instances 0

Temparary Delete service
# Completely remove the service (URL stops working)
gcloud run services delete adtech-support-poc --region us-central1

Redeploy with:

GROQ_KEY="<YOUR_GROQ_API_KEY>"
PROJECT_ID="adtech-support-poc"

gcloud run deploy adtech-support-poc \
  --image gcr.io/$PROJECT_ID/adtech-support-poc:latest \
  --platform managed \
  --region us-central1 \
  --memory 1Gi \
  --cpu 1 \
  --min-instances 0 \
  --max-instances 2 \
  --allow-unauthenticated \
  --set-env-vars "PROJECT_ID=$PROJECT_ID,KB_DATASTORE_ID=adtech-kb,GROQ_API_KEY=$GROQ_KEY"



nstall & Connect gcloud to Your Mac Terminal
Step 1 — Install gcloud CLI
Option A — Homebrew (easiest)

brew install --cask google-cloud-sdk
Option B — Direct download

# Download installer
curl -O https://dl.google.com/dl/cloudsdk/channels/rapid/downloads/google-cloud-cli-darwin-arm.tar.gz

# For Intel Mac use:
# curl -O https://dl.google.com/dl/cloudsdk/channels/rapid/downloads/google-cloud-cli-darwin-x86_64.tar.gz

# Extract and install
tar -xf google-cloud-cli-darwin-arm.tar.gz
./google-cloud-sdk/install.sh
Step 2 — Restart terminal
# Close terminal and reopen, then verify install
gcloud version
Should show:

Google Cloud SDK 470.x.x
Step 3 — Login to your Google account
gcloud auth login
This opens a browser window → sign in with your Google account → click Allow → come back to terminal.

# Terminal shows:
You are now logged in as: your@gmail.com
Step 4 — Set Application Default Credentials
# This is what your Spring Boot app uses to call Vertex AI
gcloud auth application-default login
Opens browser again → sign in → Allow.

Step 5 — Create or set your GCP project
# Create a new project
gcloud projects create adtech-support-poc --name="AdTech Support POC"

# Set it as active project
gcloud config set project adtech-support-poc

# Verify
gcloud config list
Shows:

[core]
account = your@gmail.com
project = adtech-support-poc
Step 6 — Link billing account
# See your billing account ID
gcloud billing accounts list

# Output:
# ACCOUNT_ID            NAME                OPEN
# 01XXXX-XXXXXX-XXXXXX  My Billing Account  True

# Link to project
gcloud billing projects link adtech-support-poc \
  --billing-account=01XXXX-XXXXXX-XXXXXX
Step 7 — Verify everything works
# Check auth
gcloud auth list
# Should show your email with * (active)

# Check project
gcloud config get project
# Should show: adtech-support-poc

# Test API call
gcloud services list --enabled
# Shows enabled APIs on your project
Full sequence in one go
# 1. Install
brew install --cask google-cloud-sdk

# 2. Restart terminal, then:

# 3. Login
gcloud auth login
gcloud auth application-default login

# 4. Create project
gcloud projects create adtech-support-poc
gcloud config set project adtech-support-poc

# 5. Link billing
gcloud billing accounts list
gcloud billing projects link adtech-support-poc --billing-account=YOUR_ACCOUNT_ID

# 6. Enable APIs
gcloud services enable \
  aiplatform.googleapis.com \
  discoveryengine.googleapis.com \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  storage.googleapis.com

# 7. Confirm
gcloud config list








Remove Card Detail

Option 1 — Just Delete the Project (Easiest)
# Delete the entire GCP project
# This stops ALL billing immediately
gcloud projects delete adtech-support-poc
GCP automatically stops charging when the project is deleted. You don't even need to touch the credit card.

Option 2 — Remove Credit Card from GCP Console
1. Go to: https://console.cloud.google.com/billing
2. Click your Billing Account name
3. Click "Account Management" (left sidebar)
4. Click "Cancel Billing Account"
   → This removes your card and closes billing
   
   
   Safest Order of Operations
Step 1 — Delete GCP project
  gcloud projects delete adtech-support-poc
Step 2 — Wait 24 hours
  (GCP processes final usage bill)
Step 3 — Go to console.cloud.google.com/billing
  → Verify $0 balance / no pending charges
Step 4 — Cancel billing account
  → Account Management → Cancel Billing Account
  → Credit card is removed
  
  
  
  
  
  ----------------------
  How Deploy GCP
  
  Step 1 — Verify gcloud is connected
gcloud auth list
gcloud config get project
Should show your email and project. If project not set:

gcloud config set project YOUR_PROJECT_ID
Step 2 — Enable APIs
gcloud services enable \
  aiplatform.googleapis.com \
  discoveryengine.googleapis.com \
  run.googleapis.com \
  cloudbuild.googleapis.com \
  artifactregistry.googleapis.com \
  storage.googleapis.com
Wait ~2 minutes.

Step 3 — Create cloudbuild.yaml
cd /Users/ashish.kanchan/eclipse-workspace/adtech-support-poc

ashish.kanchan@TILLT10369 adtech-support-poc % 
Created
cloudbuild.yaml
+28
-0
Step 4 — Setup KB datastore
cd /Users/ashish.kanchan/eclipse-workspace/adtech-support-poc

export PROJECT_ID=$(gcloud config get project)
echo "Project: $PROJECT_ID"

chmod +x setup-kb.sh
./setup-kb.sh
Takes ~10 minutes. Wait for all 6 ✓ verification checks.

Step 5 — Submit build to Cloud Build
export PROJECT_ID=$(gcloud config get project)

gcloud builds submit \
  --config cloudbuild.yaml \
  --timeout=20m \
  .
What happens on GCP:

Cloud Build server receives your code
  → maven:3.9-eclipse-temurin-21 compiles the JAR  (~2 min)
  → Docker builds the image                         (~1 min)
  → Image pushed to gcr.io/$PROJECT_ID/...          (~1 min)
Total: ~4-5 minutes
Watch live logs in terminal or at:

https://console.cloud.google.com/cloud-build/builds
Step 6 — Deploy to Cloud Run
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
Step 7 — Get URL and test
# Get live URL
SERVICE_URL=$(gcloud run services describe adtech-support-poc \
  --region us-central1 \
  --format "value(status.url)")

echo "Live at: $SERVICE_URL"

# Health check first
curl "$SERVICE_URL/actuator/health"

# First real test
curl -X POST "$SERVICE_URL/api/v1/support/query" \
  -H "Content-Type: application/json" \
  -d '{
    "query": "My campaign is not delivering any impressions",
    "advertiserId": "ADV-8821",
    "campaignId": "CMP-4491"
  }' | python3 -m json.tool
All 7 steps in one script
Save this and run if you want everything in one go:

#!/bin/bash
set -e

export PROJECT_ID=$(gcloud config get project)
echo "Deploying to project: $PROJECT_ID"

# APIs
gcloud services enable \
  aiplatform.googleapis.com discoveryengine.googleapis.com \
  run.googleapis.com cloudbuild.googleapis.com \
  artifactregistry.googleapis.com storage.googleapis.com

# KB setup
cd /Users/ashish.kanchan/eclipse-workspace/adtech-support-poc
chmod +x setup-kb.sh && ./setup-kb.sh

# Build + Deploy
gcloud builds submit --config cloudbuild.yaml --timeout=20m .

gcloud run deploy adtech-support-poc \
  --image gcr.io/$PROJECT_ID/adtech-support-poc:latest \
  --platform managed --region us-central1 \
  --memory 1Gi --cpu 1 \
  --min-instances 0 --max-instances 2 \
  --allow-unauthenticated \
  --set-env-vars PROJECT_ID=$PROJECT_ID,KB_DATASTORE_ID=adtech-kb

# Print URL
echo ""
echo "======================================"
echo "LIVE URL:"
gcloud run services describe adtech-support-poc \
  --region us-central1 --format "value(status.url)"
echo "======================================"
  
  
  
  
  Test RUN 
  https://adtech-support-poc-157023108617.us-central1.run.app
  
 export SERVICE_URL=$(gcloud run services describe adtech-support-poc \
    --platform=managed \
    --region=us-central1 \
    --project=adtech-support-poc \
    --format='value(status.url)')

  echo $SERVICE_URL

  Then re-run the curl. If you want a one-liner without the export:

   curl -X POST "https://adtech-support-poc-157023108617.us-central1.run.app/api/v1/support/query" \
    -H "Content-Type: application/json" \
    -d '{
      "query": "My campaign is not delivering any impressions",
      "advertiserId": "ADV-8821",
      "campaignId": "CMP-4491"
    }' | python3 -m json.tool
    
    
    
    
    
    
    
    
    
    
    <YOUR_GCP_API_KEY>
    
    
    API key details
API Key
<YOUR_GCP_API_KEY>
Name
Gemini API Key
Project name
projects/157023108617
Project number
157023108617




API_KEY="<YOUR_GCP_API_KEY>"

curl -s -X POST \
  "https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=$API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"contents":[{"role":"user","parts":[{"text":"say hello"}]}]}' \
  | python3 -m json.tool
  
  
  
  curl -s -X POST \
  "https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=<YOUR_GCP_API_KEY_2>" \
  -H "Content-Type: application/json" \
  -d '{"contents":[{"role":"user","parts":[{"text":"say hello"}]}]}' \
  | python3 -m json.tool
  
  
  
  free Appkey --->   <YOUR_GROQ_API_KEY>    (https://console.groq.com/keys)
  Before:  Request → AgentOrchestrator → VertexAIClient → Gemini (Vertex AI gRPC)
  After:   Request → AgentOrchestrator → VertexAIClient → Llama 3.3 70B (Groq REST)
  
  GROQ_KEY="<YOUR_GROQ_API_KEY>"
  curl -s -X POST "https://api.groq.com/openai/v1/chat/completions" \
  -H "Authorization: Bearer $GROQ_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "model": "llama-3.3-70b-versatile",
    "messages": [{"role":"user","content":"say hello in one line"}]
  }' | python3 -m json.tool