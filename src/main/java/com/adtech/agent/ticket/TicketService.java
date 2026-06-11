package com.adtech.agent.ticket;

import jakarta.persistence.*;
import lombok.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class TicketService {

    private final TicketRepository repository;

    public Ticket saveTicket(Ticket ticket) {
        return repository.save(ticket);
    }

    public Optional<Ticket> findById(String id) {
        return repository.findById(id);
    }

    public List<Ticket> findAll() {
        return repository.findAll();
    }

    @Entity
    @Table(name = "support_tickets")
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Ticket {
        @Id
        private String id;

        @Column(columnDefinition = "TEXT")
        private String query;

        private String advertiserId;

        @Column(columnDefinition = "TEXT")
        private String agentAnswer;

        @Column(columnDefinition = "TEXT")
        private String toolsUsed;

        private String status;

        private Instant createdAt;
        private Instant resolvedAt;
    }

    @Repository
    public interface TicketRepository extends JpaRepository<Ticket, String> {}
}
