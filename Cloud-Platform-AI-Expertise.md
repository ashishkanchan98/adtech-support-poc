# Cloud & Platform AI Expertise
> Deep practical knowledge of GCP, Vertex AI, Azure AI Foundry, and Agentic Frameworks
> Context: AdTech Support Agent POC — practical examples throughout

---

## Table of Contents
1. [GCP & Vertex AI — Models](#1-gcp--vertex-ai--models)
2. [GCP & Vertex AI — Endpoints](#2-gcp--vertex-ai--endpoints)
3. [GCP & Vertex AI — Pipelines](#3-gcp--vertex-ai--pipelines)
4. [GCP & Vertex AI — RAG / Vector Search](#4-gcp--vertex-ai--rag--vector-search)
5. [Microsoft Azure AI Foundry](#5-microsoft-azure-ai-foundry)
6. [GCP vs Azure — Side by Side](#6-gcp-vs-azure--side-by-side)
7. [Agentic AI Frameworks](#7-agentic-ai-frameworks)
8. [This Project — Where Each Platform Fits](#8-this-project--where-each-platform-fits)

---

## 1. GCP & Vertex AI — Models

### What Vertex AI Model Garden is
A catalogue of foundation models you can use, fine-tune, or deploy — all within GCP. No need to manage infrastructure.

### Model categories available

#### Google First-Party Models
```
Gemini family (most capable):
  gemini-2.0-flash-001       → Fast, cheap, multimodal (text+image+audio)
  gemini-1.5-pro-002         → Most capable, 1M token context
  gemini-1.5-flash-002       → Fast, cheaper version of Pro
  gemini-1.0-pro             → Older, stable, widely supported

Text embedding:
  text-embedding-004         → 768-dim vectors, used by Vertex AI Search
  text-multilingual-embedding-002 → multilingual support

Image / Vision:
  imagen-3.0                 → Text to image generation
  imagetext                  → Image captioning, VQA
```

#### Open Source Models (hosted by Google)
```
Meta Llama family:
  llama-3.3-70b
  llama-3.1-8b
  llama-3.2-vision

Mistral:
  mistral-7b
  mixtral-8x7b

Google open:
  gemma-2-27b
  gemma-2-9b
  codegemma-7b       → code generation
```

### How to call a model on Vertex AI
```bash
# REST API
curl -X POST \
  -H "Authorization: Bearer $(gcloud auth print-access-token)" \
  -H "Content-Type: application/json" \
  "https://us-central1-aiplatform.googleapis.com/v1/projects/YOUR_PROJECT/
   locations/us-central1/publishers/google/models/gemini-2.0-flash-001:generateContent" \
  -d '{
    "contents": [{"role": "user", "parts": [{"text": "Hello"}]}],
    "generationConfig": { "temperature": 0.2, "maxOutputTokens": 2048 }
  }'
```

```java
// Java SDK (as used in original VertexAIClient.java)
PredictionServiceClient client = PredictionServiceClient.create(
    PredictionServiceSettings.newBuilder()
        .setEndpoint("us-central1-aiplatform.googleapis.com:443")
        .build());

GenerateContentRequest request = GenerateContentRequest.newBuilder()
    .setModel("projects/PROJECT/locations/us-central1/publishers/google/models/gemini-2.0-flash-001")
    .addAllContents(history)
    .addAllTools(tools)
    .setGenerationConfig(GenerationConfig.newBuilder()
        .setTemperature(0.2f)
        .setMaxOutputTokens(2048)
        .build())
    .build();

GenerateContentResponse response = client.generateContent(request);
```

### Model selection guide
```
Use case                          → Recommended model
─────────────────────────────────────────────────────────
Simple Q&A, classification        → gemini-2.0-flash-001
Complex reasoning, long context   → gemini-1.5-pro-002
Code generation                   → gemini-2.0-flash-001 or codegemma
Multimodal (images + text)        → gemini-2.0-flash-001
Embeddings for search             → text-embedding-004
Fine-tuning (open weights needed) → llama-3.3-70b or gemma-2-27b
Cost-sensitive production         → gemini-2.0-flash-001 or llama-3.1-8b
```

### In this AdTech project
```
Originally targeted: gemini-1.5-pro-002 (Vertex AI)
Problem:             Vertex AI Generative AI terms not accepted → 404
Workaround:          Switched to Groq (llama-3.3-70b) via REST API
Production path:     Vertex AI Gemini once terms accepted in Console
```

---

## 2. GCP & Vertex AI — Endpoints

### What an Endpoint is
A deployed model instance with a stable URL that your application calls. Vertex AI manages scaling, health, and traffic routing.

### Types of endpoints

#### Shared Endpoints (Publisher Models)
```
Used for foundation models — no deployment needed
URL pattern:
  https://us-central1-aiplatform.googleapis.com/v1/projects/{project}/
  locations/us-central1/publishers/google/models/{model}:generateContent

Characteristics:
  ✓ No setup — just call the URL
  ✓ Auto-scaled by Google
  ✓ Pay per token (no idle cost)
  ✗ Shared infrastructure — rate limits apply
  ✗ No custom model weights
```

#### Dedicated Endpoints
```
Used for fine-tuned or custom models
You deploy to your own endpoint:

gcloud ai endpoints create \
  --display-name="adtech-support-model" \
  --region=us-central1

gcloud ai endpoints deploy-model ENDPOINT_ID \
  --model=MODEL_ID \
  --region=us-central1 \
  --min-replica-count=1 \
  --max-replica-count=5 \
  --machine-type=n1-standard-4

URL: https://us-central1-aiplatform.googleapis.com/v1/projects/{project}/
     locations/us-central1/endpoints/{endpoint_id}:predict

Characteristics:
  ✓ Your own model weights (fine-tuned Llama etc.)
  ✓ No rate limits from other users
  ✓ Custom hardware (GPU types)
  ✓ Predictable latency
  ✗ Pay even when idle (dedicated machines running)
  ✗ Need to manage scaling config
```

### Online vs Batch Prediction
```
Online (real-time):
  /predict endpoint
  Response in milliseconds to seconds
  Use for: interactive support chat, real-time diagnosis
  This project uses online prediction

Batch:
  BigQuery or GCS input → process thousands of records → GCS output
  Response in minutes to hours
  Use for: bulk ticket re-analysis, historical data processing
  Example: Re-run all unresolved tickets through new model version

gcloud ai custom-jobs create \
  --display-name="batch-ticket-reanalysis" \
  --region=us-central1 \
  --worker-pool-spec=machine-type=n1-standard-4,\
    replica-count=1,\
    container-image-uri=gcr.io/PROJECT/batch-processor
```

### Traffic splitting between model versions
```
# A/B test two model versions
# 80% traffic to stable model, 20% to new model

gcloud ai endpoints update ENDPOINT_ID \
  --region=us-central1 \
  --traffic-split=MODEL_V1_ID=80,MODEL_V2_ID=20

# Monitor metrics, then promote new version
gcloud ai endpoints update ENDPOINT_ID \
  --traffic-split=MODEL_V2_ID=100
```

---

## 3. GCP & Vertex AI — Pipelines

### What Vertex AI Pipelines is
An orchestration system for ML workflows — data prep → training → evaluation → deployment. Built on Kubeflow Pipelines.

### Why pipelines matter
```
Without pipelines (manual process):
  1. Engineer manually runs data prep script
  2. Manually triggers training job
  3. Manually evaluates model
  4. Manually deploys if good
  5. Forgets to log parameters
  6. Can't reproduce yesterday's run

With Vertex AI Pipelines:
  1. Automated, reproducible, versioned
  2. Each step is a container
  3. Full lineage tracking
  4. Conditional logic (deploy only if accuracy > threshold)
  5. Scheduled runs
  6. Visual DAG in Console
```

### Pipeline anatomy
```python
from kfp import dsl
from kfp.v2 import compiler
from google.cloud import aiplatform

# Define pipeline components (each runs in its own container)

@dsl.component(base_image="python:3.11")
def preprocess_tickets(
    raw_data_path: str,
    processed_data_path: dsl.Output[dsl.Dataset]
):
    """Load resolved tickets, format as training examples"""
    import json
    # Load from BigQuery, format for fine-tuning
    ...

@dsl.component(base_image="python:3.11")
def fine_tune_model(
    training_data: dsl.Input[dsl.Dataset],
    model_artifact: dsl.Output[dsl.Model],
    base_model: str = "llama-3.3-70b"
):
    """Fine-tune Llama on AdTech support data"""
    ...

@dsl.component(base_image="python:3.11")
def evaluate_model(
    model: dsl.Input[dsl.Model],
    eval_metrics: dsl.Output[dsl.Metrics]
) -> float:
    """Run evaluation on held-out ticket set"""
    ...

@dsl.component(base_image="python:3.11")
def deploy_model(
    model: dsl.Input[dsl.Model],
    endpoint_id: str
):
    """Deploy to Vertex AI endpoint"""
    ...

# Define the pipeline DAG
@dsl.pipeline(name="adtech-model-pipeline")
def adtech_training_pipeline(
    project: str,
    raw_data_path: str,
    accuracy_threshold: float = 0.85
):
    preprocess_op = preprocess_tickets(raw_data_path=raw_data_path)

    fine_tune_op = fine_tune_model(
        training_data=preprocess_op.outputs["processed_data_path"],
        base_model="llama-3.3-70b"
    )

    eval_op = evaluate_model(
        model=fine_tune_op.outputs["model_artifact"]
    )

    # Conditional deployment — only if accuracy meets threshold
    with dsl.Condition(eval_op.output > accuracy_threshold):
        deploy_model(
            model=fine_tune_op.outputs["model_artifact"],
            endpoint_id="adtech-support-endpoint"
        )

# Compile and run
compiler.Compiler().compile(adtech_training_pipeline, "pipeline.json")

aiplatform.PipelineJob(
    display_name="adtech-weekly-retrain",
    template_path="pipeline.json",
    parameter_values={
        "project": "adtech-support-poc",
        "raw_data_path": "gs://adtech-tickets/resolved/"
    }
).submit()
```

### Relevant pipeline for this project
```
Weekly AdTech Support Agent Pipeline:

┌──────────────────────────────────────────────┐
│  TRIGGER: Every Monday 2AM UTC                │
└──────────────────┬───────────────────────────┘
                   ↓
        ┌──────────────────────┐
        │  Extract Tickets     │
        │  BigQuery → GCS      │
        │  Last 7 days resolved│
        └──────────┬───────────┘
                   ↓
        ┌──────────────────────┐
        │  Update KB Docs      │
        │  New issues → JSON   │
        │  → Vertex AI Search  │
        └──────────┬───────────┘
                   ↓
        ┌──────────────────────┐
        │  Evaluate Agent      │
        │  Run test queries    │
        │  Check accuracy      │
        └──────────┬───────────┘
                   ↓
         accuracy > 85%?
              │
        YES ──┘── NO
        │              │
        ↓              ↓
   Keep current    Alert team
   deployment      for review
```

---

## 4. GCP & Vertex AI — RAG / Vector Search

### Full RAG architecture on GCP

```
┌─────────────────────────────────────────────────────────────┐
│                    INGESTION (offline)                       │
│                                                             │
│  Your docs (JSON/PDF/HTML)                                  │
│       ↓                                                     │
│  Cloud Storage (GCS)                                        │
│       ↓                                                     │
│  Vertex AI Search import API                                │
│       ↓                                                     │
│  text-embedding-004  → 768-dim vectors                      │
│       ↓                                                     │
│  ScaNN Index (Approximate Nearest Neighbour)                │
│       ↓                                                     │
│  Datastore: adtech-kb  (ready to query)                     │
└─────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────┐
│                    RETRIEVAL (online, per query)             │
│                                                             │
│  User query: "campaign not delivering"                      │
│       ↓                                                     │
│  text-embedding-004  → query vector                         │
│       ↓                                                     │
│  ScaNN search → top-K nearest document vectors              │
│       ↓                                                     │
│  BM25 keyword re-ranking (hybrid search)                    │
│       ↓                                                     │
│  Return: ranked docs + snippets + AI summary                │
└─────────────────────────────────────────────────────────────┘

┌─────────────────────────────────────────────────────────────┐
│                    GENERATION                               │
│                                                             │
│  Retrieved docs + User query                                │
│       ↓                                                     │
│  Gemini / Llama (LLM)                                       │
│       ↓                                                     │
│  Grounded answer with citations                             │
└─────────────────────────────────────────────────────────────┘
```

### Vertex AI Search vs Vector Search — two products

#### Vertex AI Search (used in this project)
```
Managed, end-to-end RAG solution
  → You upload documents
  → Google handles: chunking, embedding, indexing, serving, AI summary
  → Best for: document search, support KB, enterprise search

KnowledgeBaseClient.java:
  SearchRequest → Vertex AI Search → ranked docs + AI summary
```

#### Vertex AI Vector Search (lower-level)
```
Just the vector database — you manage everything else
  → You provide: pre-computed embeddings
  → Google provides: ScaNN index + serving
  → Best for: custom embedding models, recommendation systems

Code example:
  from google.cloud import aiplatform

  # Create index
  my_index = aiplatform.MatchingEngineIndex.create_tree_ah_index(
      display_name="adtech-embeddings",
      dimensions=768,
      approximate_neighbors_count=150
  )

  # Deploy index to endpoint
  my_index_endpoint = aiplatform.MatchingEngineIndexEndpoint.create(
      display_name="adtech-search-endpoint",
      public_endpoint_enabled=True
  )

  my_index_endpoint.deploy_index(
      index=my_index,
      deployed_index_id="adtech_deployed"
  )

  # Query
  response = my_index_endpoint.find_neighbors(
      deployed_index_id="adtech_deployed",
      queries=[query_embedding],
      num_neighbors=5
  )
```

### Grounding — connecting LLM to Vertex AI Search
```java
// Advanced: use Vertex AI grounding directly in GenerateContentRequest
// This automatically retrieves and injects KB content

GenerateContentRequest request = GenerateContentRequest.newBuilder()
    .setModel(model)
    .addAllContents(history)
    .setTools(Tool.newBuilder()
        .setRetrieval(Retrieval.newBuilder()
            .setVertexAiSearch(VertexAISearch.newBuilder()
                .setDatastore("projects/PROJECT/locations/global/
                               collections/default_collection/
                               dataStores/adtech-kb")
                .build())
            .build())
        .build())
    .build();
// Gemini automatically searches KB and cites sources in response
// No need for separate searchKnowledgeBase tool call
```

---

## 5. Microsoft Azure AI Foundry

### What it is
Azure's unified platform for building, deploying, and managing AI applications. Previously called Azure OpenAI + Azure ML + Azure AI Services — now consolidated under AI Foundry.

### Core components

#### Azure AI Foundry Portal
```
URL: https://ai.azure.com

What you do here:
  → Create AI Projects (like GCP projects)
  → Browse model catalogue (similar to Vertex AI Model Garden)
  → Deploy models to endpoints
  → Manage API keys and connections
  → Monitor costs and usage
```

#### Model Catalogue
```
OpenAI models (Azure-hosted):
  gpt-4o                  → Most capable, multimodal
  gpt-4o-mini             → Faster, cheaper
  gpt-4-turbo             → Previous generation
  o1, o1-mini             → Reasoning models
  o3-mini                 → Latest reasoning

Open source models:
  llama-3.3-70b           → Meta (serverless or dedicated)
  mistral-large           → Mistral AI
  phi-4                   → Microsoft's own small model
  cohere-command-r        → Cohere

Embedding models:
  text-embedding-3-large  → 3072 dims
  text-embedding-3-small  → 1536 dims (cheaper)
  text-embedding-ada-002  → Legacy, 1536 dims
```

#### Azure OpenAI Service
```python
# Python SDK
from openai import AzureOpenAI

client = AzureOpenAI(
    azure_endpoint="https://YOUR-RESOURCE.openai.azure.com",
    api_key="YOUR_API_KEY",
    api_version="2024-10-21"
)

# Chat completion with tool calling
response = client.chat.completions.create(
    model="gpt-4o",           # deployment name (not model name)
    messages=[
        {"role": "system", "content": "You are an AdTech support agent..."},
        {"role": "user", "content": "Campaign not delivering"}
    ],
    tools=[{
        "type": "function",
        "function": {
            "name": "getCampaignStatus",
            "description": "Fetch live status of a campaign",
            "parameters": {
                "type": "object",
                "properties": {
                    "campaignId": {"type": "string"}
                },
                "required": ["campaignId"]
            }
        }
    }],
    tool_choice="auto",
    temperature=0.2,
    max_tokens=2048
)
```

#### Azure AI Search (RAG equivalent of Vertex AI Search)
```python
from azure.search.documents import SearchClient
from azure.search.documents.indexes import SearchIndexClient
from azure.search.documents.indexes.models import (
    SearchIndex, SearchField, SearchFieldDataType,
    VectorSearch, HnswAlgorithmConfiguration,
    VectorSearchProfile, SemanticConfiguration
)
from azure.core.credentials import AzureKeyCredential

# Create search index with vector fields
index = SearchIndex(
    name="adtech-kb",
    fields=[
        SearchField(name="id", type=SearchFieldDataType.String, key=True),
        SearchField(name="title", type=SearchFieldDataType.String),
        SearchField(name="content", type=SearchFieldDataType.String),
        SearchField(name="category", type=SearchFieldDataType.String, filterable=True),
        SearchField(
            name="contentVector",
            type=SearchFieldDataType.Collection(SearchFieldDataType.Single),
            vector_search_dimensions=1536,
            vector_search_profile_name="adtech-profile"
        )
    ],
    vector_search=VectorSearch(
        algorithms=[HnswAlgorithmConfiguration(name="adtech-hnsw")],
        profiles=[VectorSearchProfile(
            name="adtech-profile",
            algorithm_configuration_name="adtech-hnsw"
        )]
    )
)

# Search — hybrid (vector + keyword)
results = search_client.search(
    search_text="campaign not delivering impressions",  # keyword
    vector_queries=[{
        "vector": query_embedding,    # semantic
        "k_nearest_neighbors": 3,
        "fields": "contentVector"
    }],
    top=3
)
```

#### Azure AI Foundry — Prompt Flow
```
Visual pipeline builder for LLM applications (similar to Vertex AI Pipelines)

Flow types:
  Standard flow:  Sequential LLM calls
  Chat flow:      Multi-turn conversations
  Evaluation flow: Test and score your LLM app

Example Prompt Flow for AdTech Support:
  ┌──────────────┐
  │  User Input  │
  └──────┬───────┘
         ↓
  ┌──────────────┐
  │  Entity      │
  │  Extraction  │ ← LLM extracts campaignId, dealId etc.
  └──────┬───────┘
         ↓
  ┌──────────────┐
  │  Tool Calls  │ ← parallel API calls
  └──────┬───────┘
         ↓
  ┌──────────────┐
  │  KB Search   │ ← Azure AI Search
  └──────┬───────┘
         ↓
  ┌──────────────┐
  │  Generate    │ ← GPT-4o synthesises answer
  │  Response    │
  └──────────────┘
```

### Azure AI Foundry — Agents (preview)
```python
from azure.ai.projects import AIProjectClient
from azure.ai.projects.models import FunctionTool, ToolSet

# Create agent with tools (similar to this project's design)
project_client = AIProjectClient.from_connection_string(
    conn_str="eastus.api.azureml.ms;SUBSCRIPTION;RG;PROJECT",
    credential=DefaultAzureCredential()
)

# Define tools
def get_campaign_status(campaign_id: str) -> dict:
    return {"status": "PAUSED", "budget": "$0.00", ...}

toolset = ToolSet()
toolset.add(FunctionTool({get_campaign_status}))

# Create agent
agent = project_client.agents.create_agent(
    model="gpt-4o",
    name="adtech-support-agent",
    instructions="You are an expert AdTech support agent...",
    toolset=toolset
)

# Create thread and run
thread = project_client.agents.create_thread()
project_client.agents.create_message(
    thread_id=thread.id,
    role="user",
    content="My campaign is not delivering"
)

run = project_client.agents.create_and_process_run(
    thread_id=thread.id,
    agent_id=agent.id
)
```

---

## 6. GCP vs Azure — Side by Side

| Capability | GCP (Vertex AI) | Azure (AI Foundry) |
|---|---|---|
| **Foundation models** | Gemini 2.0, Llama, Gemma | GPT-4o, o1, Llama, Phi |
| **Model hosting** | Vertex AI Model Garden | Azure AI Foundry Model Catalogue |
| **Dedicated endpoints** | Vertex AI Endpoints | Azure OpenAI deployments |
| **Vector database** | Vertex AI Vector Search | Azure AI Search (vector fields) |
| **Managed RAG** | Vertex AI Search | Azure AI Search + Azure OpenAI |
| **Pipeline orchestration** | Vertex AI Pipelines (Kubeflow) | Azure ML Pipelines / Prompt Flow |
| **Agent framework** | Vertex AI Agent Builder | Azure AI Foundry Agents |
| **Monitoring** | Vertex AI Model Monitoring | Azure AI Studio Monitoring |
| **Fine-tuning** | Vertex AI Supervised Tuning | Azure OpenAI Fine-tuning |
| **Serverless inference** | Publisher model endpoints | Azure OpenAI Service |
| **Auth** | Google IAM / ADC | Azure AD / Managed Identity |
| **SDK** | `google-cloud-aiplatform` | `azure-ai-projects`, `openai` |
| **Free tier** | $300 credit (90 days) | $200 credit (30 days) |
| **Best for** | Google ecosystem, GKE, BigQuery | Microsoft ecosystem, Azure services |

### Same concept, different name
```
GCP                              Azure
─────────────────────────────────────────────────────
Vertex AI Model Garden      →    AI Foundry Model Catalogue
Vertex AI Endpoints         →    Azure OpenAI Deployments
Vertex AI Search            →    Azure AI Search
Vertex AI Vector Search     →    Azure AI Search (vector)
Vertex AI Pipelines         →    Azure ML Pipelines
Vertex AI Workbench         →    Azure ML Notebooks
Cloud Run                   →    Azure Container Apps
GCS                         →    Azure Blob Storage
BigQuery                    →    Azure Synapse / Fabric
IAM                         →    Azure RBAC / Entra ID
```

### Choosing between them
```
Choose GCP Vertex AI if:
  → Already using Google Cloud (GKE, BigQuery, GCS)
  → Need Gemini models (best multimodal)
  → Want 1M token context window
  → Need tight BigQuery + ML integration

Choose Azure AI Foundry if:
  → Already using Azure (AKS, Azure SQL, Blob)
  → Need OpenAI GPT-4o / o1 models specifically
  → Microsoft enterprise contracts (EA agreements)
  → Need Microsoft 365 / Teams integration
  → HIPAA / FedRAMP compliance (Azure has more certifications)
```

---

## 7. Agentic AI Frameworks

Frameworks that handle the agentic loop, tool management, memory, and multi-agent coordination — so you don't build from scratch.

---

### Framework 1: LangChain (most popular)
```
What: Python/JS framework for building LLM applications
Use: Tool calling, RAG chains, agents, memory management

Python example — AdTech agent with LangChain:

from langchain_groq import ChatGroq
from langchain.agents import create_tool_calling_agent, AgentExecutor
from langchain.tools import tool
from langchain_core.prompts import ChatPromptTemplate

# Define tools
@tool
def get_campaign_status(campaign_id: str) -> dict:
    """Fetch live status of a campaign"""
    return {"status": "PAUSED", "budget": "$0.00", "bid": "$0.95"}

@tool
def search_knowledge_base(query: str) -> dict:
    """Search AdTech support knowledge base"""
    return {"results": ["Campaign delivery checklist..."]}

# Create agent
llm = ChatGroq(model="llama-3.3-70b-versatile", temperature=0.2)

tools = [get_campaign_status, search_knowledge_base]

prompt = ChatPromptTemplate.from_messages([
    ("system", "You are an expert AdTech support agent..."),
    ("human", "{input}"),
    ("placeholder", "{agent_scratchpad}")
])

agent = create_tool_calling_agent(llm, tools, prompt)
executor = AgentExecutor(agent=agent, tools=tools, verbose=True)

result = executor.invoke({
    "input": "Why is campaign CMP-4491 not delivering?"
})

Key features:
  → Tool calling loop built-in (replaces AgentOrchestrator.java)
  → LangGraph for complex multi-step flows
  → LangSmith for tracing and debugging
  → 100s of integrations (databases, APIs, vector stores)
  → Memory: ConversationBufferMemory, VectorStoreMemory
```

---

### Framework 2: LlamaIndex
```
What: Data framework for LLM apps — specialises in RAG and data ingestion
Use: Best choice when RAG is the core feature

from llama_index.core import VectorStoreIndex, SimpleDirectoryReader
from llama_index.llms.groq import Groq
from llama_index.core.tools import FunctionTool
from llama_index.core.agent import ReActAgent

# Load and index KB documents
documents = SimpleDirectoryReader("kb-docs/").load_data()
index = VectorStoreIndex.from_documents(documents)
query_engine = index.as_query_engine()

# Create tool from KB
kb_tool = FunctionTool.from_defaults(
    fn=query_engine.query,
    name="search_knowledge_base",
    description="Search AdTech support KB"
)

# Create agent
llm = Groq(model="llama-3.3-70b-versatile")
agent = ReActAgent.from_tools(
    [kb_tool, get_campaign_status_tool],
    llm=llm,
    verbose=True
)

response = agent.chat("Campaign CMP-4491 not delivering")

Key features:
  → Best-in-class RAG pipeline
  → 50+ vector store integrations
  → Document loaders (PDF, HTML, Confluence, Notion)
  → Sub-question decomposition
  → Knowledge graphs
```

---

### Framework 3: CrewAI (multi-agent)
```
What: Framework for coordinating multiple specialised AI agents
Use: When you need Agent-to-Agent collaboration

from crewai import Agent, Task, Crew, Process
from crewai.tools import tool

# Define specialist agents
campaign_analyst = Agent(
    role="Campaign Performance Analyst",
    goal="Diagnose campaign delivery and performance issues",
    backstory="Expert in DSP campaign management with 10 years experience",
    tools=[get_campaign_status, get_hourly_spend, get_pacing_settings],
    llm="groq/llama-3.3-70b-versatile"
)

deal_specialist = Agent(
    role="PMP Deal Specialist",
    goal="Diagnose PMP deal configuration and bid request issues",
    backstory="Expert in programmatic deal negotiation and SSP integrations",
    tools=[get_deal_status, get_seat_mapping, get_bid_stream],
    llm="groq/llama-3.3-70b-versatile"
)

support_writer = Agent(
    role="Support Response Writer",
    goal="Write clear actionable support responses for advertisers",
    backstory="Expert technical writer specialising in AdTech support",
    tools=[search_knowledge_base],
    llm="groq/llama-3.3-70b-versatile"
)

# Define tasks
diagnose_campaign = Task(
    description="Analyse campaign {campaign_id} delivery issues",
    expected_output="List of root causes with evidence from tool data",
    agent=campaign_analyst
)

diagnose_deal = Task(
    description="Analyse deal {deal_id} bid request issues",
    expected_output="Root cause of zero bid requests",
    agent=deal_specialist
)

write_response = Task(
    description="Write support response combining all diagnoses",
    expected_output="Ranked actionable response for advertiser",
    agent=support_writer,
    context=[diagnose_campaign, diagnose_deal]  # depends on both
)

# Run crew
crew = Crew(
    agents=[campaign_analyst, deal_specialist, support_writer],
    tasks=[diagnose_campaign, diagnose_deal, write_response],
    process=Process.hierarchical,  # manager coordinates agents
    verbose=True
)

result = crew.kickoff(inputs={
    "campaign_id": "CMP-4491",
    "deal_id": "DEAL-7723"
})
```

---

### Framework 4: AutoGen (Microsoft)
```
What: Microsoft's multi-agent conversation framework
Use: Agents that converse with each other to solve problems

import autogen

# Config
config_list = [{
    "model": "llama-3.3-70b-versatile",
    "api_key": "gsk_...",
    "base_url": "https://api.groq.com/openai/v1"
}]

# Define agents
support_agent = autogen.AssistantAgent(
    name="AdTechSupportAgent",
    system_message="You are an expert AdTech support agent...",
    llm_config={"config_list": config_list}
)

campaign_tools_agent = autogen.AssistantAgent(
    name="CampaignToolsAgent",
    system_message="You execute campaign diagnostic tools...",
    llm_config={"config_list": config_list}
)

user_proxy = autogen.UserProxyAgent(
    name="UserProxy",
    human_input_mode="NEVER",
    code_execution_config={"work_dir": "tools"}
)

# Agents converse to solve the problem
user_proxy.initiate_chat(
    support_agent,
    message="Campaign CMP-4491 is not delivering impressions"
)
# support_agent → asks campaign_tools_agent for data
# campaign_tools_agent → executes tools → returns data
# support_agent → synthesises final answer
```

---

### Framework 5: Google ADK (Agent Development Kit)
```
What: Google's framework for building agents on Vertex AI
Use: Native GCP integration, production deployments on Vertex AI Agent Builder

from google.adk.agents import Agent
from google.adk.tools import FunctionTool
from google.adk.runners import VertexAIRunner

# Define agent
adtech_agent = Agent(
    name="adtech-support",
    model="gemini-2.0-flash-001",
    instruction="You are an expert AdTech support agent...",
    tools=[
        FunctionTool(get_campaign_status),
        FunctionTool(search_knowledge_base),
        FunctionTool(get_deal_status)
    ]
)

# Deploy to Vertex AI Agent Builder
runner = VertexAIRunner(
    project="adtech-support-poc",
    location="us-central1"
)
runner.deploy(adtech_agent)

Key features:
  → Native Vertex AI integration
  → Session management built-in
  → Evaluation framework
  → Multi-agent support via AgentTool
  → Direct integration with Vertex AI Search for RAG
```

---

### Framework comparison

| Framework | Best for | Language | Multi-agent | RAG built-in |
|---|---|---|---|---|
| **LangChain** | General purpose, most integrations | Python/JS | Via LangGraph | Yes |
| **LlamaIndex** | RAG-heavy applications | Python | Limited | Best-in-class |
| **CrewAI** | Specialist agent teams | Python | Core feature | Yes |
| **AutoGen** | Agent conversations | Python | Core feature | Via plugins |
| **Google ADK** | GCP-native deployment | Python | Via AgentTool | Via Vertex AI Search |
| **Spring AI** | Java Spring Boot apps | Java | Limited | Yes |
| **Semantic Kernel** | .NET / C# apps | C#/Python | Yes | Yes |

---

## 8. This Project — Where Each Platform Fits

### Current state (POC)
```
Component              Technology Used
────────────────────────────────────────────────────────────
LLM                    Groq API (llama-3.3-70b) — REST
Tool calling           Custom (AdTechToolDefinitions.java)
Agentic loop           Custom (AgentOrchestrator.java)
RAG / Vector Search    Vertex AI Search (adtech-kb)
Orchestration          Spring Boot @Async
Deployment             Cloud Run (GCP)
Database               H2 in-memory
Framework              None — built from scratch
```

### Production path
```
Component              Production Technology
────────────────────────────────────────────────────────────
LLM                    Vertex AI Gemini 2.0 Flash (once terms accepted)
                       OR Azure OpenAI GPT-4o (if Azure preferred)
Tool calling           LangChain tools OR Google ADK FunctionTool
Agentic loop           LangChain AgentExecutor OR Google ADK
RAG                    Vertex AI Search (already production-ready)
                       OR Azure AI Search
Orchestration          Vertex AI Pipelines (weekly retrain)
Deployment             Cloud Run → GKE (for higher scale)
Database               Cloud SQL PostgreSQL
Framework              Google ADK (if staying GCP)
                       LangChain (if multi-cloud)
Fine-tuning            Vertex AI Supervised Tuning on resolved tickets
Monitoring             Vertex AI Model Monitoring + Cloud Logging
```

### Migration path from custom to LangChain
```java
// Current: Custom AgentOrchestrator.java (~140 lines)
while (toolCallRound < maxToolCalls) {
    GenerateContentResponse response = vertexAI.generate(history, tools);
    if (!hasFunctionCalls(response)) return finalAnswer;
    List<ToolResult> results = executeInParallel(functionCalls);
    appendToHistory(results);
    toolCallRound++;
}

// Future: LangChain (5 lines)
AgentExecutor executor = AgentExecutor.builder()
    .agent(create_tool_calling_agent(llm, tools, prompt))
    .tools(tools)
    .maxIterations(6)
    .build();
return executor.invoke(userQuery);
```

---

*File: Cloud-Platform-AI-Expertise.md*
*Project: AdTech Support Agent POC*
*Last updated: 2026-06-06*
