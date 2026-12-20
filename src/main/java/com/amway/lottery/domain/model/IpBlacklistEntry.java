package com.amway.lottery.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "ip_blacklist")
public class IpBlacklistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ip_address", nullable = false, unique = true, length = 64)
    private String ipAddress;

    @Column(nullable = false, length = 255)
    private String reason;

    @Column(name = "country_code", length = 16)
    private String countryCode;

    @Column(name = "violation_count", nullable = false)
    private int violationCount;

    @Column(nullable = false)
    private boolean permanent;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IpBlacklistEntry() {
    }

    public IpBlacklistEntry(
            String ipAddress,
            String reason,
            String countryCode,
            boolean permanent,
            Instant expiresAt
    ) {
        this.ipAddress = ipAddress;
        this.reason = reason;
        this.countryCode = countryCode;
        this.violationCount = 1;
        this.permanent = permanent;
        this.expiresAt = permanent ? null : expiresAt;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void recordViolation(String reason, String countryCode, boolean permanent, Instant expiresAt) {
        this.violationCount++;
        this.reason = reason;
        if (countryCode != null) {
            this.countryCode = countryCode;
        }
        this.permanent = this.permanent || permanent;
        this.expiresAt = this.permanent ? null : expiresAt;
        this.updatedAt = Instant.now();
    }

    public boolean isActiveAt(Instant now) {
        return permanent || (expiresAt != null && expiresAt.isAfter(now));
    }

    public Long getId() { return id; }
    public String getIpAddress() { return ipAddress; }
    public String getReason() { return reason; }
    public String getCountryCode() { return countryCode; }
    public int getViolationCount() { return violationCount; }
    public boolean isPermanent() { return permanent; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
