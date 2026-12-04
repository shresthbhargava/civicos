package com.civicos.platform.domain.report.domain;

import com.civicos.platform.domain.account.domain.Role;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.Instant;

/** One line of a report's history. Written once and never changed. */
@Entity
@Immutable
@Table(name = "report_events")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReportEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "report_id", nullable = false)
    private Long reportId;

    @Column(name = "actor_id")
    private Long actorId;

    @Enumerated(EnumType.STRING)
    // Null for automatic routing, which no person performs
    @Column(name = "actor_role", length = 20)
    private Role actorRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ReportEventType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private ReportStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", length = 20)
    private ReportStatus toStatus;

    @Column(length = 2000)
    private String note;

    @Column(name = "citizen_visible", nullable = false)
    private boolean citizenVisible;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
