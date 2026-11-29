package com.sharkbuz.production.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.sharkbuz.shared.BaseEntity;
import com.sharkbuz.shared.Json;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Print-on-demand partner with capability list (method codes). */
@Entity
@Table(name = "partners", uniqueConstraints = @UniqueConstraint(name = "uk_partners_code", columnNames = "code"))
@Getter
@Setter
public class Partner extends BaseEntity {
    public enum Status { ACTIVE, PAUSED, INACTIVE }

    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 40)
    private String code;
    @Column(nullable = false, length = 30)
    private String partnerType = "POD";
    @Column(length = 160)
    private String contactEmail;
    @Column(length = 80)
    private String city;
    @Column(columnDefinition = "TEXT")
    private String capabilitiesJson = "[]";
    /** Reference to credentials in a secrets manager - never the secret itself. */
    @Column(length = 120)
    private String credentialsRef;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.ACTIVE;
    private boolean primaryPartner;
    private boolean fallbackPartner;
    private int dispatchSlaHours = 72;

    public List<String> capabilities() {
        List<String> c = Json.read(capabilitiesJson, new TypeReference<List<String>>() {
        });
        return c == null ? List.of() : c;
    }

    public interface Repo extends JpaRepository<Partner, java.util.UUID> {
        Optional<Partner> findByCode(String code);

        List<Partner> findAllByOrderByNameAsc();
    }
}
