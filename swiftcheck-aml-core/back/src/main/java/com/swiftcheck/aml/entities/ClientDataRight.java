package com.swiftcheck.aml.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Dataset Yente qu'une application cliente a le droit d'interroger. */
@Entity
@Table(name = "client_data_right",
       uniqueConstraints = @UniqueConstraint(name = "uk_client_data_right_application_dataset",
                                             columnNames = {"client_application_id", "dataset"}))
@Getter
@Setter
@NoArgsConstructor
public class ClientDataRight {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_application_id", nullable = false)
    private ClientApplication clientApplication;

    @Column(name = "dataset", nullable = false)
    private String dataset;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
