package com.civicos.platform.domain.report.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "report_categories")
@Getter
@NoArgsConstructor
public class ReportCategory {

    @Id
    @Column(length = 30)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;
}
