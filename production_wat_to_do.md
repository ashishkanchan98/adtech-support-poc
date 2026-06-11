# GCP Vertex AI — Deep Production Knowledge
# Context: adtech-support-poc / adtech-mcp-server / adtech-mcp-client

=========================================================
  CURRENT STATE OF YOUR SYSTEM
=========================================================

  adtech-support-poc / adtech-mcp-client
    LLM      : Groq REST (llama-3.3-70b) via GroqClient.java
    Types    : google-cloud-aiplatform protobuf (Content, Part, FunctionCall...)
    KB Search: Vertex AI Search / Discovery Engine  <- KnowledgeBaseClient.java

  adtech-mcp-server
    KB Search: same Discovery Engine
    Tools    : pure mock Java — no AI

  Gap: you use Vertex AI's Java protobuf types but Groq's REST endpoint.
       Full Vertex AI means replacing Groq with native Gemini gRPC/REST
       and upgrading KB from Discovery Engine to Vector Search + RAG Engine.

=========================================================
  UPGRADE PATH SUMMARY
=========================================================

  Current                          Recommended Upgrade
  ──────────────────────────────────────────────────────
  Groq / Llama 3.3 (free tier)  →  gemini-2.0-flash-001
                                    (same protobuf types, just
                                     swap endpoint + auth)

  Discovery Engine (Vertex Search) → Vertex AI RAG Engine
                                     (simpler, Gemini-native,
                                      no infrastructure to manage)

  RAG Engine at scale (>500K docs) → Vertex AI Vector Search
                                     + text-embedding-004
                                     + Hybrid RRF

  Model evaluation: ad hoc         → Vertex AI Pipelines
                                     (eval pipeline runs on
                                      new model before promote)

  Groq rate limit retries          → Vertex AI quota auto-scaling
                                     (no retry code needed)

  H2 in-memory ticket store        → Cloud Spanner or Firestore
                                     (survives Cloud Run restarts)


=========================================================
  1. MODELS
=========================================================

  -------------------------------------------------------
  1a. The Vertex AI Model Landscape
  -------------------------------------------------------

  VERTEX AI MODEL GARDEN

  First-party (Google)            Third-party (via Model Garden)
  ─────────────────────           ──────────────────────────────
  Gemini 2.0 Flash     <- fast    Llama 3.3 70B   <- your current LLM
  Gemini 2.0 Flash-Lite           Mistral Large
  Gemini 1.5 Pro       <- best    Claude 3.5 Sonnet (Anthropic)
  Gemini 1.5 Flash                Meta Llama Guard

  Embedding Models
  ─────────────────
  text-embedding-004  <- current best  (768 dims)
  textembedding-gecko@003              (768 dims)
  multimodalembedding@001              (image + text)

  -------------------------------------------------------
  1b. Model Selection for AdTech Support Use Case
  -------------------------------------------------------

  Model                  Context window  Tool use  Speed       Cost              Best for
  ─────────────────────────────────────────────────────────────────────────────────────────
  Gemini 2.0 Flash       1M tokens       Yes       Very fast   $0.075/1M input   PRODUCTION DEFAULT
  Gemini 1.5 Pro         2M tokens       Yes       Slower      $1.25/1M input    Complex multi-doc
  Gemini 2.0 Flash-Lite  1M tokens       Yes       Fastest     $0.018/1M input   High-volume simple
  Llama 3.3 70B (Groq)   128K            Yes       Fast        Free tier         POC / dev only

  Production recommendation: gemini-2.0-flash-001
  — parallel tool calls, 1M context, fast, cheap.

  -------------------------------------------------------
  1c. Replacing GroqClient with Native Vertex AI Gemini
  -------------------------------------------------------

  File: adtech-mcp-client/src/main/java/com/adtech/mcp/client/llm/GeminiClient.java

  ```java
  package com.adtech.mcp.client.llm;

  import com.google.cloud.aiplatform.v1.*;
  import com.google.cloud.aiplatform.v1.GenerationConfig;
  import lombok.extern.slf4j.Slf4j;
  import org.springframework.beans.factory.annotation.Value;
  import org.springframework.stereotype.Component;
  import java.io.IOException;
  import java.util.List;

  @Slf4j
  @Component
  public class GeminiClient {

      @Value("${vertex.location:us-central1}")
      private String location;

      @Value("${vertex.project-id}")
      private String projectId;

      @Value("${vertex.model:gemini-2.0-flash-001}")
      private String model;

      @Value("${agent.system-prompt}")
      private String systemPrompt;

      public GenerateContentResponse generate(List<Content> history, List<Tool> tools) {
          String endpoint = location + "-aiplatform.googleapis.com:443";

          PredictionServiceSettings settings;
          try {
              settings = PredictionServiceSettings.newBuilder()
                  .setEndpoint(endpoint)
                  .build();
          } catch (IOException e) {
              throw new RuntimeException("Failed to build Vertex AI settings", e);
          }

          try (PredictionServiceClient client = PredictionServiceClient.create(settings)) {

              String modelName = String.format(
                  "projects/%s/locations/%s/publishers/google/models/%s",
                  projectId, location, model);

              GenerateContentRequest.Builder reqBuilder = GenerateContentRequest.newBuilder()
                  .setModel(modelName)
                  // System instruction — dedicated field, not a "system" role message
                  .setSystemInstruction(Content.newBuilder()
                      .addParts(Part.newBuilder().setText(systemPrompt).build())
                      .build())
                  .setGenerationConfig(GenerationConfig.newBuilder()
                      .setTemperature(0.2f)
                      .setMaxOutputTokens(2048)
                      .build())
                  .addAllContents(history);

              if (!tools.isEmpty()) {
                  reqBuilder.addAllTools(tools);
                  reqBuilder.setToolConfig(ToolConfig.newBuilder()
                      .setFunctionCallingConfig(FunctionCallingConfig.newBuilder()
                          .setMode(FunctionCallingConfig.Mode.AUTO)
                          .build())
                      .build());
              }

              GenerateContentResponse response = client.generateContent(reqBuilder.build());

              // Log token usage for cost tracking
              if (response.hasUsageMetadata()) {
                  UsageMetadata usage = response.getUsageMetadata();
                  log.info("Tokens: prompt={} completion={} total={}",
                      usage.getPromptTokenCount(),
                      usage.getCandidatesTokenCount(),
                      usage.getTotalTokenCount());
              }
              return response;

          } catch (Exception e) {
              log.error("Vertex AI call failed: {}", e.getMessage(), e);
              throw new RuntimeException("Gemini API failed: " + e.getMessage(), e);
          }
      }

      public static Content userMessage(String text) {
          return Content.newBuilder().setRole("user")
              .addParts(Part.newBuilder().setText(text).build()).build();
      }

      public static boolean hasFunctionCalls(GenerateContentResponse r) {
          if (r.getCandidatesCount() == 0) return false;
          return r.getCandidates(0).getContent().getPartsList()
              .stream().anyMatch(Part::hasFunctionCall);
      }

      public static List<FunctionCall> extractFunctionCalls(GenerateContentResponse r) {
          return r.getCandidates(0).getContent().getPartsList()
              .stream().filter(Part::hasFunctionCall)
              .map(Part::getFunctionCall).toList();
      }

      public static String extractText(GenerateContentResponse r) {
          return r.getCandidates(0).getContent().getPartsList()
              .stream().filter(Part::hasText).map(Part::getText)
              .findFirst().orElse("");
      }
  }
  ```

  Key differences vs GroqClient.java:
  - No manual JSON serialization/deserialization
  - SystemInstruction is a dedicated field (not a "system" role message)
  - Token usage in UsageMetadata — exact counts, not estimates
  - Authentication via ADC automatically on Cloud Run (no key files)
  - No rate limit retry logic — Vertex AI handles quotas at GCP layer

  application.yml changes needed:
  ```yaml
  vertex:
    project-id: ${PROJECT_ID}
    location: us-central1
    model: gemini-2.0-flash-001   # ALWAYS PIN — never use "gemini-2.0-flash" (floats to latest)

  agent:
    system-prompt: "You are an expert AdTech support agent..."
    max-tool-calls: 6
  ```

  -------------------------------------------------------
  1d. Production Model Management
  -------------------------------------------------------

  MODEL VERSIONING — always pin, never use "latest"
    gemini-2.0-flash       <- floats, breaks prod silently
    gemini-2.0-flash-001   <- pinned, safe for production

  QUOTAS — the #1 production gotcha
    Default (us-central1, Gemini 2.0 Flash):
      Online prediction requests/min : 1,000 RPM
      Input tokens/min               : 4,000,000 TPM
      Output tokens/min              : 80,000 TPM

    Check:
      gcloud alpha quotas list --service=aiplatform.googleapis.com \
        --project=$PROJECT_ID | grep gemini

    Request increase:
      Console -> IAM & Admin -> Quotas -> search "gemini"

  CROSS-REGION FALLBACK for resilience:
    private static final List<String> REGIONS = List.of(
        "us-central1",    // primary
        "us-east4",       // fallback 1
        "europe-west4"    // fallback 2
    );

  FINE-TUNING (Supervised Fine Tuning) — when to use:
    Use when:
    - 100+ labeled (query -> ideal answer) examples collected
    - Base model tone/format is consistently wrong
    - Domain-specific terminology needed
    - Cost reduction goal (fine-tuned Flash can match Pro at 80% less cost)

    For AdTech system:
    - Collect 200 tickets where agent answer was rated "excellent"
    - Fine-tune gemini-2.0-flash-001 on those examples
    - Result: shorter prompts needed, better AdTech terminology

    gcloud ai custom-jobs create \
      --region=us-central1 \
      --display-name=adtech-gemini-finetune \
      --config=finetune_config.yaml


=========================================================
  2. ENDPOINTS
=========================================================

  -------------------------------------------------------
  2a. Two Types — Know Which to Use
  -------------------------------------------------------

  ONLINE PREDICTION ENDPOINT            SERVERLESS (no endpoint needed)
  ────────────────────────────          ───────────────────────────────
  Your own dedicated machines           Gemini via PredictionServiceClient
  Deploy custom / fine-tuned models     No warmup, no scaling config
  Traffic splitting between versions    Quota-based, not machine-based
  Cold start: 60-120s                   What GeminiClient above uses
  Cost: machine hours regardless        Cost: per token only

  Use for:                              Use for:
  - custom-trained models               - Gemini 1.5/2.0 models
  - custom embedding endpoints          - any Google-published model
  - OSS models from Model Garden

  -------------------------------------------------------
  2b. Online Prediction Endpoint — Java setup
  -------------------------------------------------------

  ```java
  // One-time setup via SDK or Console
  EndpointServiceClient endpointClient = EndpointServiceClient.create();

  // Create endpoint
  CreateEndpointRequest createReq = CreateEndpointRequest.newBuilder()
      .setParent("projects/" + projectId + "/locations/" + location)
      .setEndpoint(Endpoint.newBuilder()
          .setDisplayName("adtech-support-endpoint")
          .build())
      .build();
  Endpoint endpoint = endpointClient.createEndpointAsync(createReq).get(); // ~60s

  // Deploy model to endpoint
  DeployModelRequest deployReq = DeployModelRequest.newBuilder()
      .setEndpoint(endpoint.getName())
      .setDeployedModel(DeployedModel.newBuilder()
          .setModel("projects/" + projectId + "/locations/" + location
                    + "/models/adtech-finetuned@1")
          .setDisplayName("v1")
          .setDedicatedResources(DedicatedResources.newBuilder()
              .setMachineSpec(MachineSpec.newBuilder()
                  .setMachineType("n1-standard-4")  // 4 vCPU, 15GB RAM
                  .build())
              .setMinReplicaCount(1)
              .setMaxReplicaCount(5)   // auto-scales up to 5
              .build())
          .build())
      .putTrafficSplit(deployedModelId, 100)
      .build();
  endpointClient.deployModelAsync(deployReq).get();
  ```

  -------------------------------------------------------
  2c. Traffic Splitting — A/B testing model versions
  -------------------------------------------------------

  ```java
  // 90% traffic to current model, 10% to new version
  Map<String, Integer> trafficSplit = new HashMap<>();
  trafficSplit.put("deployedModelId-v1", 90);
  trafficSplit.put("deployedModelId-v2", 10);   // canary

  UpdateEndpointRequest req = UpdateEndpointRequest.newBuilder()
      .setEndpoint(Endpoint.newBuilder()
          .setName(endpointName)
          .putAllTrafficSplit(trafficSplit)
          .build())
      .setUpdateMask(FieldMask.newBuilder().addPaths("traffic_split").build())
      .build();
  endpointClient.updateEndpoint(req);
  ```

  gcloud equivalent (easier for ops team):
    gcloud ai endpoints deploy-model $ENDPOINT_ID \
      --region=us-central1 \
      --model=$NEW_MODEL_VERSION \
      --traffic-split=OLD_DEPLOYED_MODEL_ID=90,NEW_DEPLOYED_MODEL_ID=10

  -------------------------------------------------------
  2d. Calling Custom vs Serverless Endpoint — same API
  -------------------------------------------------------

  // Serverless Gemini:
  // "projects/{p}/locations/{l}/publishers/google/models/gemini-2.0-flash-001"

  // Custom/fine-tuned endpoint:
  // "projects/{p}/locations/{l}/endpoints/{endpoint_id}"

  Only the model name format changes — everything else in GeminiClient.java
  stays identical.

  -------------------------------------------------------
  2e. Private Endpoint (VPC) — production security requirement
  -------------------------------------------------------

  # Create private endpoint — traffic never leaves Google network
  gcloud ai endpoints create \
    --region=us-central1 \
    --display-name=adtech-private-endpoint \
    --network=projects/$PROJECT_NUMBER/global/networks/default \
    --enable-private-service-connect

  # Connect Cloud Run service via VPC connector:
  gcloud run services update adtech-mcp-client \
    --vpc-connector=my-vpc-connector \
    --vpc-egress=private-ranges-only


=========================================================
  3. PIPELINES
=========================================================

  -------------------------------------------------------
  3a. What Vertex AI Pipelines Is
  -------------------------------------------------------

  Vertex AI Pipelines runs Kubeflow Pipelines v2 on managed infrastructure.
  Each step runs in its own container. Inputs/outputs tracked as artifacts.
  Entire run is reproducible and auditable by run ID.

  PIPELINE = DAG of containerized steps

  Step 1        Step 2         Step 3          Step 4
  Ingest data → Preprocess → Train/Tune  →  Evaluate
  (GCS bucket)  (chunk docs)  (SFT job)      (metrics)
       │              │             │              │
       └──────────────┴─────────────┴──────────────┘
              Artifact lineage tracked
              Parameters logged
              Reproducible by run ID

  -------------------------------------------------------
  3b. KB Refresh Pipeline — most relevant for your system
  -------------------------------------------------------

  ```python
  # pipeline.py — Python for pipeline definition
  # (runs on Vertex, not in your Spring app)
  from kfp import dsl
  from google.cloud import aiplatform

  @dsl.component(base_image="python:3.11",
                 packages_to_install=["google-cloud-storage"])
  def fetch_new_docs(gcs_bucket: str, output_dir: dsl.Output[dsl.Dataset]):
      """Pull latest AdTech policy docs from GCS."""
      from google.cloud import storage
      client = storage.Client()
      bucket = client.bucket(gcs_bucket)
      # download blobs to output_dir.path
      ...

  @dsl.component(base_image="python:3.11",
                 packages_to_install=["langchain-text-splitters"])
  def chunk_and_embed(
          raw_docs: dsl.Input[dsl.Dataset],
          chunk_size: int,
          chunk_overlap: int,
          embeddings: dsl.Output[dsl.Dataset]):
      """Chunk documents and generate embeddings via Vertex AI."""
      from vertexai.language_models import TextEmbeddingModel
      model = TextEmbeddingModel.from_pretrained("text-embedding-004")
      # chunk -> embed -> write to embeddings.path
      ...

  @dsl.component(base_image="python:3.11",
                 packages_to_install=["google-cloud-aiplatform[vectorsearch]"])
  def upsert_to_vector_search(
          embeddings: dsl.Input[dsl.Dataset],
          index_id: str,
          metrics: dsl.Output[dsl.Metrics]):
      """Push new embeddings into Vertex AI Vector Search index."""
      from google.cloud import aiplatform
      index = aiplatform.MatchingEngineIndex(index_name=index_id)
      index.upsert_datapoints(datapoints=[...])
      metrics.log_metric("upserted_count", count)
      ...

  @dsl.pipeline(name="adtech-kb-refresh",
                description="Nightly KB re-indexing")
  def kb_refresh_pipeline(
          gcs_bucket: str = "adtech-kb-docs",
          chunk_size: int = 512,
          chunk_overlap: int = 50,
          index_id: str = "adtech-vector-index"):
      fetch = fetch_new_docs(gcs_bucket=gcs_bucket)
      chunk = chunk_and_embed(
          raw_docs=fetch.outputs["output_dir"],
          chunk_size=chunk_size,
          chunk_overlap=chunk_overlap)
      upsert_to_vector_search(
          embeddings=chunk.outputs["embeddings"],
          index_id=index_id)
  ```

  Compile and schedule:
  ```python
  from kfp import compiler
  from google.cloud import aiplatform

  compiler.Compiler().compile(
      pipeline_func=kb_refresh_pipeline,
      package_path="kb_refresh_pipeline.yaml")

  aiplatform.init(project=PROJECT_ID, location="us-central1")

  job = aiplatform.PipelineJob(
      display_name="adtech-kb-nightly",
      template_path="kb_refresh_pipeline.yaml",
      pipeline_root=f"gs://{PROJECT_ID}-pipelines/",
      parameter_values={"gcs_bucket": "adtech-kb-docs", "chunk_size": 512})

  # One-off run
  job.run(sync=True)

  # Scheduled (nightly at 2 AM):
  job.create_schedule(cron="0 2 * * *")
  ```

  -------------------------------------------------------
  3c. Model Evaluation Pipeline
  -------------------------------------------------------

  ```python
  @dsl.pipeline(name="adtech-model-eval")
  def model_eval_pipeline(
          test_queries_gcs: str,
          model_a: str = "gemini-2.0-flash-001",
          model_b: str = "gemini-2.0-flash-lite-001"):

      eval_a = run_eval(model=model_a, test_data=test_queries_gcs)
      eval_b = run_eval(model=model_b, test_data=test_queries_gcs)
      compare = compare_models(
          metrics_a=eval_a.outputs["metrics"],
          metrics_b=eval_b.outputs["metrics"],
          threshold_latency_ms=5000,
          threshold_quality_score=0.85)
      # Conditionally promote model_b to production endpoint
      with dsl.If(compare.outputs["b_is_better"] == "true"):
          deploy_to_endpoint(model=model_b)
  ```

  -------------------------------------------------------
  3d. Pipeline Artifacts and Lineage
  -------------------------------------------------------

  Every output from every step is tracked automatically.
  Console: Vertex AI -> Experiments -> Artifacts

  Query lineage programmatically:
  ```python
  aiplatform.Artifact.list(
      filter='metadata.pipeline_name="adtech-kb-refresh"',
      order_by="create_time desc")
  ```

  A deployed model links back to: training data -> preprocessing -> evaluation -> deployment


=========================================================
  4. RAG / VECTOR SEARCH
=========================================================

  -------------------------------------------------------
  4a. Three Layers — Know Which to Use
  -------------------------------------------------------

  LAYER 1: Vertex AI Search (Discovery Engine)
    What you have now in KnowledgeBaseClient.java
    Managed, no-code ingestion, AI summary included
    Best for: document search with business UI, managed indexing
    Limit: opaque ranking, no control over embeddings

  LAYER 2: Vertex AI Vector Search (Matching Engine)
    Low-latency ANN (approximate nearest neighbor)
    You control embeddings, chunking, metadata filtering
    Best for: production RAG pipelines, high QPS, filtering
    Latency: ~5ms at 1M vectors, ~20ms at 1B vectors

  LAYER 3: Vertex AI RAG Engine (Corpus API — newest, simplest)
    Managed RAG: upload docs -> get grounded Gemini responses
    Handles chunking, embedding, retrieval, grounding automatically
    Best for: fast setup, Gemini-native, no custom plumbing

  -------------------------------------------------------
  4b. Upgrading KnowledgeBaseClient to Vertex AI RAG Engine
  -------------------------------------------------------

  File: adtech-mcp-server/src/main/java/com/adtech/mcp/server/apis/RagKnowledgeBaseClient.java

  ```java
  package com.adtech.mcp.server.apis;

  import com.google.cloud.aiplatform.v1beta1.*;
  import lombok.extern.slf4j.Slf4j;
  import org.springframework.beans.factory.annotation.Value;
  import org.springframework.stereotype.Component;
  import java.util.List;
  import java.util.Map;
  import java.util.stream.Collectors;

  @Slf4j
  @Component
  public class RagKnowledgeBaseClient {

      @Value("${vertex.project-id}")
      private String projectId;

      @Value("${vertex.location:us-central1}")
      private String location;

      @Value("${vertex.rag.corpus-id}")
      private String ragCorpusId;

      public Map<String, Object> search(String query, int maxResults) {
          log.info("RAG search: query='{}' maxResults={}", query, maxResults);
          String endpoint = location + "-aiplatform.googleapis.com:443";

          try (VertexRagServiceClient client = VertexRagServiceClient.create(
                  VertexRagServiceSettings.newBuilder().setEndpoint(endpoint).build())) {

              String corpusName = String.format(
                  "projects/%s/locations/%s/ragCorpora/%s",
                  projectId, location, ragCorpusId);

              RetrieveContextsRequest req = RetrieveContextsRequest.newBuilder()
                  .setParent(String.format("projects/%s/locations/%s", projectId, location))
                  .setVertexRagStore(RetrieveContextsRequest.VertexRagStore.newBuilder()
                      .addRagResources(RetrieveContextsRequest.VertexRagStore.RagResource.newBuilder()
                          .setRagCorpus(corpusName)
                          .build())
                      .setSimilarityTopK(maxResults)
                      .setVectorDistanceThreshold(0.5)  // filter low-relevance chunks
                      .build())
                  .setQuery(RagQuery.newBuilder()
                      .setText(query)
                      .build())
                  .build();

              RetrieveContextsResponse response = client.retrieveContexts(req);

              List<Map<String, Object>> results = response.getContexts()
                  .getContextsList().stream()
                  .map(ctx -> Map.<String, Object>of(
                      "text",          ctx.getText(),
                      "sourceUri",     ctx.getSourceUri(),
                      "score",         ctx.getScore(),
                      "sourceDisplay", ctx.getSourceDisplayName()))
                  .collect(Collectors.toList());

              return Map.of(
                  "query",   query,
                  "count",   results.size(),
                  "results", results);

          } catch (Exception e) {
              log.error("RAG search failed: {}", e.getMessage());
              return Map.of("error", e.getMessage(), "query", query, "count", 0, "results", List.of());
          }
      }
  }
  ```

  Set up the RAG Corpus (one-time):
    # Create corpus
    gcloud ai rag-corpora create \
      --display-name="adtech-kb" \
      --description="AdTech support knowledge base" \
      --location=us-central1

    # Upload documents from GCS (auto-chunks + embeds)
    gcloud ai rag-files import \
      --rag-corpus=CORPUS_ID \
      --gcs-uris=gs://adtech-kb-docs/ \
      --chunk-size=512 \
      --chunk-overlap=50 \
      --location=us-central1

  application.yml additions:
    vertex:
      rag:
        corpus-id: ${RAG_CORPUS_ID}

  -------------------------------------------------------
  4c. Vertex AI Vector Search — Production RAG at Scale
  -------------------------------------------------------

  Use when you need: sub-10ms retrieval, metadata filtering,
  >100K documents, custom embeddings.

  Architecture:
    Documents -> Chunked -> Embedded (text-embedding-004) -> Index (GCS JSON)
                                                                  |
    Query -> Embed query -> ANN search -> top-K chunks -> pass to Gemini

  EMBEDDING CLIENT (Java)
  File: adtech-mcp-server/src/main/java/com/adtech/mcp/server/apis/EmbeddingClient.java

  ```java
  package com.adtech.mcp.server.apis;

  import com.google.cloud.aiplatform.v1.*;
  import com.google.protobuf.Value;
  import lombok.extern.slf4j.Slf4j;
  import org.springframework.beans.factory.annotation.Value;
  import org.springframework.stereotype.Component;
  import java.util.List;

  @Slf4j
  @Component
  public class EmbeddingClient {

      @Value("${vertex.project-id}")
      private String projectId;

      @Value("${vertex.location:us-central1}")
      private String location;

      // text-embedding-004: 768 dimensions, current best quality
      private static final String EMBEDDING_MODEL = "text-embedding-004";

      public List<Float> embed(String text) {
          String endpoint = location + "-aiplatform.googleapis.com:443";
          String modelName = String.format(
              "projects/%s/locations/%s/publishers/google/models/%s",
              projectId, location, EMBEDDING_MODEL);

          try (PredictionServiceClient client = PredictionServiceClient.create(
                  PredictionServiceSettings.newBuilder().setEndpoint(endpoint).build())) {

              com.google.protobuf.Struct instance = com.google.protobuf.Struct.newBuilder()
                  .putFields("content", Value.newBuilder().setStringValue(text).build())
                  // task_type matters for quality:
                  //   RETRIEVAL_DOCUMENT for docs being indexed
                  //   RETRIEVAL_QUERY    for search queries at runtime
                  .putFields("task_type", Value.newBuilder()
                      .setStringValue("RETRIEVAL_DOCUMENT").build())
                  .build();

              PredictResponse response = client.predict(
                  PredictRequest.newBuilder()
                      .setEndpoint(modelName)
                      .addInstances(com.google.protobuf.Value.newBuilder()
                          .setStructValue(instance).build())
                      .build());

              // Extract the 768-dim float vector
              com.google.protobuf.Value embeddings = response.getPredictions(0)
                  .getStructValue().getFieldsOrThrow("embeddings");

              return embeddings.getStructValue()
                  .getFieldsOrThrow("values")
                  .getListValue()
                  .getValuesList()
                  .stream()
                  .map(v -> (float) v.getNumberValue())
                  .toList();

          } catch (Exception e) {
              log.error("Embedding failed for text length {}: {}", text.length(), e.getMessage());
              throw new RuntimeException("Embedding failed", e);
          }
      }
  }
  ```

  CREATE AND POPULATE VECTOR SEARCH INDEX

    # Create index (done once)
    gcloud ai indexes create \
      --display-name="adtech-kb-index" \
      --description="AdTech support KB — 768d text-embedding-004" \
      --metadata-file=index_metadata.json \
      --region=us-central1

    # index_metadata.json:
    # {
    #   "contentsDeltaUri": "gs://adtech-kb-embeddings/",
    #   "config": {
    #     "dimensions": 768,
    #     "approximateNeighborsCount": 150,
    #     "distanceMeasureType": "DOT_PRODUCT_DISTANCE",
    #     "algorithm_config": {
    #       "treeAhConfig": { "leafNodeEmbeddingCount": 1000 }
    #     }
    #   }
    # }

    # Deploy index to endpoint (for online queries)
    gcloud ai index-endpoints create \
      --display-name="adtech-kb-endpoint" \
      --region=us-central1

    gcloud ai index-endpoints deploy-index $INDEX_ENDPOINT_ID \
      --index=$INDEX_ID \
      --deployed-index-id="adtech_kb" \
      --display-name="adtech-kb-deployed" \
      --region=us-central1

  VECTOR SEARCH QUERY CLIENT (Java)
  File: adtech-mcp-server/src/main/java/com/adtech/mcp/server/apis/VectorSearchClient.java

  ```java
  package com.adtech.mcp.server.apis;

  import com.google.cloud.aiplatform.v1.*;
  import lombok.RequiredArgsConstructor;
  import lombok.extern.slf4j.Slf4j;
  import org.springframework.beans.factory.annotation.Value;
  import org.springframework.stereotype.Component;
  import java.util.List;
  import java.util.Map;
  import java.util.stream.Collectors;

  @Slf4j
  @Component
  @RequiredArgsConstructor
  public class VectorSearchClient {

      private final EmbeddingClient embeddingClient;

      @Value("${vertex.vector-search.index-endpoint}")
      private String indexEndpoint;  // {project}.{location}.aiplatform.googleapis.com

      @Value("${vertex.vector-search.deployed-index-id}")
      private String deployedIndexId;

      public Map<String, Object> search(String query, int topK) {
          // 1. Embed the query (use RETRIEVAL_QUERY task type)
          List<Float> queryVector = embeddingClient.embed(query);

          try (MatchServiceClient matchClient = MatchServiceClient.create(
                  MatchServiceSettings.newBuilder()
                      .setEndpoint(indexEndpoint)
                      .build())) {

              FindNeighborsRequest req = FindNeighborsRequest.newBuilder()
                  .setIndexEndpoint(indexEndpoint)
                  .setDeployedIndexId(deployedIndexId)
                  .addQueries(FindNeighborsRequest.Query.newBuilder()
                      .setDatapoint(IndexDatapoint.newBuilder()
                          .setDatapointId("query")
                          .addAllFeatureVector(queryVector)
                          .build())
                      .setNeighborCount(topK)
                      .build())
                  .build();

              FindNeighborsResponse response = matchClient.findNeighbors(req);

              List<Map<String, Object>> results = response
                  .getNearestNeighbors(0)
                  .getNeighborsList()
                  .stream()
                  .map(n -> Map.<String, Object>of(
                      "id",       n.getDatapoint().getDatapointId(),
                      "distance", n.getDistance(),
                      "score",    1.0 - n.getDistance()))
                  .collect(Collectors.toList());

              return Map.of("query", query, "count", results.size(), "results", results);

          } catch (Exception e) {
              log.error("Vector search failed: {}", e.getMessage());
              return Map.of("error", e.getMessage(), "query", query, "count", 0, "results", List.of());
          }
      }
  }
  ```

  application.yml additions:
    vertex:
      vector-search:
        index-endpoint: ${VECTOR_SEARCH_ENDPOINT}
        deployed-index-id: adtech_kb

  -------------------------------------------------------
  4d. Hybrid Search — Dense + Sparse (production best practice)
  -------------------------------------------------------

  Pure vector search misses exact keyword matches (e.g. campaign ID "CMP-4491").
  Pure keyword search misses semantic matches.
  Production RAG uses both via Reciprocal Rank Fusion (RRF).

  Query: "Why is CMP-4491 not delivering?"
           |
           +-- Dense retrieval  (text-embedding-004)
           |    Finds: "campaign pacing", "budget exhaustion", "bid floor" docs
           |
           +-- Sparse retrieval (BM25 / keyword)
                Finds: docs that literally contain "CMP-4491" or "not delivering"
                            |
                            v
                   Reciprocal Rank Fusion (RRF)
                   Combines both ranked lists
                            |
                            v
                   Top-K chunks -> Gemini context

  ```java
  // HybridSearchClient.java
  public Map<String, Object> search(String query, int topK) {
      CompletableFuture<List<String>> denseIds  = CompletableFuture
          .supplyAsync(() -> vectorSearch.search(query, topK * 2));
      CompletableFuture<List<String>> sparseIds = CompletableFuture
          .supplyAsync(() -> keywordSearch.search(query, topK * 2));
      CompletableFuture.allOf(denseIds, sparseIds).join();
      return rrfMerge(denseIds.join(), sparseIds.join(), topK);
  }

  private List<String> rrfMerge(List<String> dense, List<String> sparse, int topK) {
      // RRF score = 1/(rank + 60), sum across lists
      Map<String, Double> scores = new HashMap<>();
      IntStream.range(0, dense.size())
          .forEach(i -> scores.merge(dense.get(i),  1.0/(i+61), Double::sum));
      IntStream.range(0, sparse.size())
          .forEach(i -> scores.merge(sparse.get(i), 1.0/(i+61), Double::sum));
      return scores.entrySet().stream()
          .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
          .limit(topK)
          .map(Map.Entry::getKey)
          .collect(Collectors.toList());
  }
  ```

  -------------------------------------------------------
  4e. Grounding with Google Search — real-time facts
  -------------------------------------------------------

  For queries about current AdTech news, policy changes, or live data:

  ```java
  // Add Google Search grounding to GeminiClient.java
  Tool searchTool = Tool.newBuilder()
      .setGoogleSearchRetrieval(GoogleSearchRetrieval.newBuilder()
          .setDynamicRetrievalConfig(DynamicRetrievalConfig.newBuilder()
              .setMode(DynamicRetrievalConfig.Mode.MODE_DYNAMIC)
              .setDynamicThreshold(0.7f)  // only retrieve if confidence < 0.7
              .build())
          .build())
      .build();

  List<Tool> allTools = new ArrayList<>(mcpTools);
  allTools.add(searchTool);  // Gemini decides when to search Google

  GenerateContentRequest req = GenerateContentRequest.newBuilder()
      .setModel(modelName)
      .addAllTools(allTools)   // 23 AdTech tools + Google Search
      .addAllContents(history)
      .build();
  ```


=========================================================
  CRITICAL PRODUCTION GOTCHAS
=========================================================

  1. AUTHENTICATION
     On Cloud Run -> ADC works automatically (no key files needed).
     Local dev    -> run: gcloud auth application-default login
     Never        -> put service account JSON in the codebase.

  2. REGION MATTERS FOR GEMINI
     Not all models available in all regions.
     gemini-2.0-flash: us-central1, europe-west4, asia-northeast1
     Check current availability in GCP docs before deploying to a new region.

  3. VECTOR SEARCH INDEX UPDATE LAG
     Streaming upserts: visible in ~5 seconds.
     Batch updates (GCS): full rebuild takes 30 min to 2 hours for large indexes.
     For KB freshness under 1 hour: use streaming upserts.

  4. EMBEDDING CONSISTENCY
     Always use the SAME embedding model for indexing AND querying.
     If you upgrade text-embedding-004 -> text-embedding-005:
       RE-EMBED your entire corpus and rebuild the entire index.
     There is no partial migration.

  5. CHUNK SIZE RULE OF THUMB
     Too small (< 128 tokens) : loses context, poor relevance
     Too large (> 1024 tokens): dilutes relevance score
     Sweet spot: 256-512 tokens with 10-15% overlap
     For AdTech docs (structured guides): 512 tokens, 50 token overlap

  6. PIPELINE IDEMPOTENCY
     Every pipeline component must be idempotent (safe to re-run).
     Store intermediate results in GCS with run-specific paths.
     Never write to a fixed GCS path that a concurrent run could overwrite.

  7. QUOTA ERRORS vs RATE LIMIT ERRORS
     429 from Vertex AI = rate limit (requests/min) -> exponential backoff
     429 with RESOURCE_EXHAUSTED = quota (monthly/daily) -> request quota increase
     These require different handling in client code.

  8. MODEL VERSION PINNING
     gemini-2.0-flash       <- floats to latest, breaks prod silently
     gemini-2.0-flash-001   <- pinned, safe

  9. SYSTEM INSTRUCTION vs SYSTEM ROLE MESSAGE
     Groq/OpenAI: { "role": "system", "content": "..." }
     Vertex AI Gemini: request.setSystemInstruction(Content)
     If you use a "system" role in the Contents list with Gemini, it is ignored.
     Must use the dedicated systemInstruction field.

  10. PARALLEL TOOL CALLS — Gemini supports them natively
      No configuration needed.
      Gemini 2.0 Flash can return multiple FunctionCall parts in one response,
      same as your current Groq/Llama setup via @Async + CompletableFuture.


=========================================================
  PRODUCTION DECISION TREE
=========================================================

  Q: Do you need real-time LLM calls?
     Yes -> Serverless Gemini (PredictionServiceClient, no endpoint needed)
     No  -> Batch prediction endpoint

  Q: Do you need to deploy your own fine-tuned model?
     Yes -> Online Prediction Endpoint with DedicatedResources
     No  -> Serverless (publisher model path)

  Q: How many KB documents?
     < 10,000   -> Vertex AI RAG Engine (simplest)
     10K-500K   -> Vector Search + text-embedding-004
     > 500K     -> Vector Search + Hybrid RRF + streaming upserts

  Q: Do you need to automate KB refreshes?
     Yes -> Vertex AI Pipelines (kb_refresh_pipeline, scheduled nightly)
     No  -> Manual gcloud ai rag-files import

  Q: Do you need to A/B test models?
     Yes -> Online Endpoint with traffic split (90/10 canary)
     No  -> Direct model name in application.yml

  Q: Do you need answers about live/current events?
     Yes -> Add Google Search grounding tool to Gemini request
     No  -> RAG corpus alone is sufficient


=========================================================
  RELEVANT FILES IN YOUR CODEBASE
=========================================================

  Files to replace/upgrade for full Vertex AI:
    adtech-mcp-client/src/.../llm/GroqClient.java
      -> Replace with GeminiClient.java (code above, section 1c)

    adtech-mcp-server/src/.../apis/KnowledgeBaseClient.java
    adtech-mcp-client/src/.../apis/KnowledgeBaseClient.java
      -> Replace with RagKnowledgeBaseClient.java (code above, section 4b)

  New files to add:
    adtech-mcp-server/src/.../apis/EmbeddingClient.java    (section 4c)
    adtech-mcp-server/src/.../apis/VectorSearchClient.java (section 4c)

  application.yml additions needed (adtech-mcp-client):
    vertex:
      project-id: ${PROJECT_ID}
      location: us-central1
      model: gemini-2.0-flash-001
    agent:
      system-prompt: "You are an expert AdTech support agent..."

  application.yml additions needed (adtech-mcp-server):
    vertex:
      project-id: ${PROJECT_ID}
      location: us-central1
      rag:
        corpus-id: ${RAG_CORPUS_ID}
      vector-search:
        index-endpoint: ${VECTOR_SEARCH_ENDPOINT}
        deployed-index-id: adtech_kb

  cloudbuild.yaml — add aiplatform.googleapis.com to enabled APIs:
    gcloud services enable \
      aiplatform.googleapis.com \
      run.googleapis.com \
      cloudbuild.googleapis.com \
      containerregistry.googleapis.com

  pom.xml — google-cloud-aiplatform already present.
  For RAG Engine (v1beta1 API), you may need:
    <dependency>
      <groupId>com.google.cloud</groupId>
      <artifactId>google-cloud-aiplatform</artifactId>
      <version>3.44.0</version>
      <!-- v1beta1 classes included in same artifact -->
    </dependency>
