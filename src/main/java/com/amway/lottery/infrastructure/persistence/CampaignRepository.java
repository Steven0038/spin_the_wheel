package com.amway.lottery.infrastructure.persistence;

import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.CampaignStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CampaignRepository extends JpaRepository<Campaign, Long> {
    List<Campaign> findByStatusOrderByIdAsc(CampaignStatus status);
}
