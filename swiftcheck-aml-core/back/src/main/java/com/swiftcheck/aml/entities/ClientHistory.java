package com.swiftcheck.aml.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Un appel d'une application cliente et sa réponse (preuve LCB-FT). Après la durée de conservation,
 * {@code request_json}, {@code response_json} et {@code external_reference} sont vidés ({@link #anonymizedAt}).
 */
@Entity
@Table(name = "client_history")
@Getter
@Setter
@NoArgsConstructor
public class ClientHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, unique = true, length = 36)
    private String requestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_application_id", nullable = false)
    private ClientApplication clientApplication;

    @Column(name = "called_at", nullable = false)
    private LocalDateTime calledAt;

    @Column(name = "dataset")
    private String dataset;

    @Column(name = "schema_name", length = 100)
    private String schemaName;

    @Column(name = "external_reference")
    private String externalReference;

    @Column(name = "request_json", columnDefinition = "LONGTEXT")
    private String requestJson;

    @Column(name = "response_json", columnDefinition = "LONGTEXT")
    private String responseJson;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 30)
    private ClientCallOutcome outcome;

    @Column(name = "result_count")
    private Integer resultCount;

    @Column(name = "top_score")
    private Double topScore;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(name = "anonymized_at")
    private LocalDateTime anonymizedAt;
}
