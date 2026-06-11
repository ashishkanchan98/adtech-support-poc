package com.adtech.agent.api;

import com.adtech.agent.orchestrator.AgentOrchestrator;
import com.adtech.agent.orchestrator.AgentOrchestrator.AgentContext;
import com.adtech.agent.orchestrator.AgentOrchestrator.AgentResponse;
import com.adtech.agent.ticket.TicketService;
import com.adtech.agent.ticket.TicketService.Ticket;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/support")
@RequiredArgsConstructor
public class SupportController {

    private final AgentOrchestrator orchestrator;
    private final TicketService ticketService;

    @PostMapping("/query")
    public ResponseEntity<QueryResponse> handleQuery(@Valid @RequestBody QueryRequest request) {
        log.info("Received support query: {}", request.query());

        AgentContext context = new AgentContext(
                request.advertiserId(), request.campaignId(), request.lineItemId(),
                request.creativeId(), request.dealId(), request.pixelId(),
                request.segmentId(), request.accountTier());

        AgentResponse agentResponse = orchestrator.process(request.query(), context);

        Ticket ticket = ticketService.saveTicket(Ticket.builder()
                .id(request.ticketId() != null ? request.ticketId() : UUID.randomUUID().toString())
                .query(request.query())
                .advertiserId(request.advertiserId())
                .agentAnswer(agentResponse.answer())
                .toolsUsed(String.join(",", agentResponse.toolsUsed()))
                .status(agentResponse.answer().toLowerCase().contains("escalat") ? "ESCALATED" : "RESOLVED_BY_AGENT")
                .createdAt(Instant.now())
                .build());

        return ResponseEntity.ok(new QueryResponse(
                ticket.getId(), agentResponse.answer(), agentResponse.toolsUsed(), ticket.getStatus()));
    }

    @GetMapping("/tickets/{ticketId}")
    public ResponseEntity<Ticket> getTicket(@PathVariable String ticketId) {
        return ticketService.findById(ticketId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/tickets")
    public ResponseEntity<List<Ticket>> getAllTickets() {
        return ResponseEntity.ok(ticketService.findAll());
    }

    @GetMapping("/health-check")
    public ResponseEntity<String> healthCheck() {
        return ResponseEntity.ok("AdTech Support POC is running");
    }

    public record QueryRequest(
            String ticketId,
            @NotBlank String query,
            String advertiserId,
            String campaignId,
            String lineItemId,
            String creativeId,
            String dealId,
            String pixelId,
            String segmentId,
            String accountTier) {}

    public record QueryResponse(
            String ticketId,
            String answer,
            List<String> toolsUsed,
            String status) {}
}
