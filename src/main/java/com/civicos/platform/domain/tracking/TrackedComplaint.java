package com.civicos.platform.domain.tracking;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Entity
@Table(name = "tracked_complaints")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TrackedComplaint {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 60)
    private String state;

    @Column(nullable = false, length = 120)
    private String problem;

    @Column(nullable = false, length = 200)
    private String body;

    @Column(nullable = false, length = 60)
    private String reference;

    @Column(name = "filed_on", nullable = false)
    private LocalDate filedOn;

    @Column(name = "limit_hours")
    private Integer limitHours;

    @Column(name = "resolved_on")
    private LocalDate resolvedOn;

    void setResolvedOn(LocalDate resolvedOn) {
        this.resolvedOn = resolvedOn;
    }
}
