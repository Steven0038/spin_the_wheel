package com.amway.lottery.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "draw_record")
public class DrawRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, length = 128)
    private String requestId;

    @Column(name = "draw_seq", nullable = false)
    private int drawSeq;

    @Column(name = "campaign_id", nullable = false)
    private Long campaignId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "prize_id", nullable = false)
    private Long prizeId;

    @Column(name = "prize_name_snapshot", nullable = false, length = 128)
    private String prizeNameSnapshot;

    @Column(name = "is_consolation", nullable = false)
    private boolean consolation;

    @Column(name = "is_fallback", nullable = false)
    private boolean fallback;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected DrawRecord() {
    }

    public DrawRecord(
            String requestId,
            int drawSeq,
            Long campaignId,
            Long userId,
            Long prizeId,
            String prizeNameSnapshot,
            boolean consolation,
            boolean fallback,
            String clientIp
    ) {
        this.requestId = requestId;
        this.drawSeq = drawSeq;
        this.campaignId = campaignId;
        this.userId = userId;
        this.prizeId = prizeId;
        this.prizeNameSnapshot = prizeNameSnapshot;
        this.consolation = consolation;
        this.fallback = fallback;
        this.clientIp = clientIp;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getRequestId() { return requestId; }
    public int getDrawSeq() { return drawSeq; }
    public Long getCampaignId() { return campaignId; }
    public Long getUserId() { return userId; }
    public Long getPrizeId() { return prizeId; }
    public String getPrizeNameSnapshot() { return prizeNameSnapshot; }
    public boolean isConsolation() { return consolation; }
    public boolean isFallback() { return fallback; }
    public String getClientIp() { return clientIp; }
    public Instant getCreatedAt() { return createdAt; }
}
