package com.amway.lottery.infrastructure.cache;

import java.time.Duration;
import java.util.Optional;

public interface CampaignCacheStore {

    Optional<String> get(String key);

    void set(String key, String value, Duration ttl);

    void delete(String key);
}
