package com.amway.lottery.infrastructure.persistence;

import com.amway.lottery.domain.model.IpBlacklistEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IpBlacklistRepository extends JpaRepository<IpBlacklistEntry, Long> {
    Optional<IpBlacklistEntry> findByIpAddress(String ipAddress);
    List<IpBlacklistEntry> findAllByOrderByUpdatedAtDesc();
    void deleteByIpAddress(String ipAddress);
}
