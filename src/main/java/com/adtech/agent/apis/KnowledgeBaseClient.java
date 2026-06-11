package com.adtech.agent.apis;

import com.google.cloud.discoveryengine.v1.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * KnowledgeBaseClient — wraps Vertex AI Search (Discovery Engine).
 *
 * This is called whenever Gemini invokes the "searchKnowledgeBase" tool.
 * The datastore "adtech-kb" must be created and seeded before this runs —
 * see infra/seed-knowledge-base.sh for the full setup flow.
 *
 * Vertex AI Search handles:
 *   - Embedding your uploaded documents automatically
 *   - Semantic (vector) search over them
 *   - Returning ranked snippets + an AI summary
 *
 * You do NOT write any embedding or vector search code here —
 * that is all managed by Vertex AI Search internally.
 */
@Slf4j
@Component
public class KnowledgeBaseClient {

    @Value("${gcp.project-id}")
    private String projectId;

    @Value("${gcp.knowledge-base.datastore-id}")
    private String datastoreId;          // "adtech-kb"  (from application.yml)

    @Value("${gcp.knowledge-base.serving-config}")
    private String servingConfig;        // "default_search"

    /**
     * Search the AdTech knowledge base.
     *
     * Called by ToolExecutor when Gemini requests searchKnowledgeBase().
     * Returns a map with "results" (list of doc snippets) and "summary"
     * (Vertex AI-generated answer grounded in those docs).
     *
     * @param query      Natural language search string from Gemini
     * @param maxResults How many KB articles to return (default 3)
     * @return           Map fed back to Gemini as a tool result
     */
    public Map<String, Object> search(String query, int maxResults) {
        log.info("KB search: query='{}' maxResults={}", query, maxResults);

        try (SearchServiceClient client = SearchServiceClient.create()) {

            // Build the serving config resource path
            // Format: projects/{project}/locations/global/collections/default_collection
            //         /dataStores/{datastore}/servingConfigs/{config}
            ServingConfigName servingConfigName =
                ServingConfigName.ofProjectLocationDataStoreServingConfigName(
                    projectId,
                    "global",
                    datastoreId,      // "adtech-kb"
                    servingConfig     // "default_search"
                );

            SearchRequest request = SearchRequest.newBuilder()
                .setServingConfig(servingConfigName.toString())
                .setQuery(query)
                .setPageSize(maxResults)
                .setContentSearchSpec(
                    SearchRequest.ContentSearchSpec.newBuilder()

                        // Return raw text snippets from matching docs
                        .setSnippetSpec(
                            SearchRequest.ContentSearchSpec.SnippetSpec.newBuilder()
                                .setReturnSnippet(true)
                                .setMaxSnippetCount(2)
                                .build())

                        // Also return an AI-generated summary grounded in the docs
                        .setSummarySpec(
                            SearchRequest.ContentSearchSpec.SummarySpec.newBuilder()
                                .setIncludeCitations(true)
                                .setSummaryResultCount(maxResults)
                                .setIgnoreAdversarialQuery(true)
                                .build())
                        .build())
                .build();

            SearchServiceClient.SearchPagedResponse response = client.search(request);

            // Extract results into a plain list of maps for Gemini to consume
            List<Map<String, Object>> results = new ArrayList<>();
            for (SearchResponse.SearchResult result : response.getPage().getValues()) {
                String title   = getStructField(result, "title");
                String snippet = getStructField(result, "snippets");
                String link    = getStructField(result, "link");

                results.add(Map.of(
                    "id",      result.getId(),
                    "title",   title,
                    "snippet", snippet,
                    "link",    link
                ));
            }

            // Extract the AI summary if present
            String summary = "";
            if (response.getPage().getResponse().hasSummary()) {
                summary = response.getPage().getResponse().getSummary().getSummaryText();
            }

            log.info("KB search returned {} results for query='{}'", results.size(), query);

            return Map.of(
                "query",   query,
                "count",   results.size(),
                "summary", summary,
                "results", results
            );

        } catch (Exception e) {
            log.error("Vertex AI Search failed for query='{}': {}", query, e.getMessage());
            return Map.of(
                "error",  "Knowledge base search unavailable: " + e.getMessage(),
                "query",  query,
                "count",  0,
                "results", List.of()
            );
        }
    }

    /**
     * Safely pull a string field out of a Vertex AI Search result's
     * derived struct data — returns empty string if the field is missing.
     */
    private String getStructField(SearchResponse.SearchResult result, String field) {
        try {
            com.google.protobuf.Value val =
                result.getDocument()
                      .getDerivedStructData()
                      .getFieldsOrDefault(field, com.google.protobuf.Value.getDefaultInstance());

            // "snippets" is a list value — join them
            if (val.hasListValue() && val.getListValue().getValuesCount() > 0) {
                StringBuilder sb = new StringBuilder();
                for (com.google.protobuf.Value v : val.getListValue().getValuesList()) {
                    if (v.hasStructValue()) {
                        com.google.protobuf.Value snippetVal =
                            v.getStructValue().getFieldsOrDefault(
                                "snippet", com.google.protobuf.Value.getDefaultInstance());
                        sb.append(snippetVal.getStringValue()).append(" ");
                    } else {
                        sb.append(v.getStringValue()).append(" ");
                    }
                }
                return sb.toString().trim();
            }

            return val.getStringValue();

        } catch (Exception e) {
            return "";
        }
    }
}
