package com.amway.lottery.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "prize")
public class Prize {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "campaign_id", nullable = false)
    private Long campaignId;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(name = "is_consolation", nullable = false)
    private boolean consolation;

    @Column(name = "probability_bps", nullable = false)
    private int probabilityBps;

    @Column(name = "total_stock")
    private Integer totalStock;

    @Column(name = "remaining_stock")
    private Integer remainingStock;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Version
    @Column(nullable = false)
    private long version;

    protected Prize() {
    }

    public Prize(
            Long campaignId,
            String name,
            boolean consolation,
            int probabilityBps,
            Integer totalStock,
            Integer remainingStock,
            int sortOrder
    ) {
        this.campaignId = campaignId;
        this.name = name;
        this.consolation = consolation;
        this.probabilityBps = probabilityBps;
        this.totalStock = consolation ? null : totalStock;
        this.remainingStock = consolation ? null : remainingStock;
        this.sortOrder = sortOrder;
    }

    /**
     * 供單元測試建構具有明確 ID 的獎品實例。
     */
    public static Prize forTest(
            Long id,
            Long campaignId,
            String name,
            boolean consolation,
            int probabilityBps,
            Integer totalStock,
            Integer remainingStock,
            int sortOrder
    ) {
        Prize p = new Prize(campaignId, name, consolation, probabilityBps, totalStock, remainingStock, sortOrder);
        p.id = id;
        return p;
    }

    public void updateConfig(String name, boolean consolation, int probabilityBps, Integer totalStock, Integer remainingStock, int sortOrder) {
        this.name = name;
        this.consolation = consolation;
        this.probabilityBps = probabilityBps;
        this.totalStock = consolation ? null : totalStock;
        this.remainingStock = consolation ? null : remainingStock;
        this.sortOrder = sortOrder;
    }

    public boolean hasStock() {
        return consolation || (remainingStock != null && remainingStock > 0);
    }

    public Long getId() { return id; }
    public Long getCampaignId() { return campaignId; }
    public String getName() { return name; }
    public boolean isConsolation() { return consolation; }
    public int getProbabilityBps() { return probabilityBps; }
    public Integer getTotalStock() { return totalStock; }
    public Integer getRemainingStock() { return remainingStock; }
    public int getSortOrder() { return sortOrder; }
    public long getVersion() { return version; }
}
