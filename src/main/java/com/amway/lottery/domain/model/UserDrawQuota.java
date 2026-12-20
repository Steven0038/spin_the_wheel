package com.amway.lottery.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user_draw_quota")
public class UserDrawQuota {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_id", nullable = false)
    private Long campaignId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "used_count", nullable = false)
    private int usedCount;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UserDrawQuota() {
    }

    public UserDrawQuota(Long campaignId, Long userId, int usedCount) {
        this.campaignId = campaignId;
        this.userId = userId;
        this.usedCount = usedCount;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getCampaignId() { return campaignId; }
    public Long getUserId() { return userId; }
    public int getUsedCount() { return usedCount; }
    public Instant getUpdatedAt() { return updatedAt; }
}
