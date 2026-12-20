package com.amway.lottery.infrastructure.risk;

import com.amway.lottery.config.LotteryProperties;
import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.exception.AddressNotFoundException;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * MaxMind GeoIP2 地區封鎖服務（承襲實戰經驗並修正容器化 Fat JAR 踩坑）：
 * <ul>
 *   <li>優先讀取環境變數 {@code GEOIP_DB_PATH} 掛載的外部 {@code .mmdb} 檔，其次以 {@code InputStream}
 *       從 classpath 載入（絕不使用 {@code File(getResource().path)}，避免打包成 Fat JAR 後拋出 FileNotFoundException）。</li>
 *   <li>私有網段與 Loopback IP（例如本機測試與 K8s 健康檢查探針）自動放行，避免誤傷內部通訊。</li>
 *   <li>若未掛載 MaxMind 授權資料庫，仍可安全啟動並支援動態測試注入 / 降級放行。</li>
 * </ul>
 */
@Service
public class GeoIpService {

    private static final Logger log = LoggerFactory.getLogger(GeoIpService.class);

    private final LotteryProperties properties;
    private final Set<String> blockedCountryCodes = ConcurrentHashMap.newKeySet();
    private volatile DatabaseReader databaseReader;

    public GeoIpService(LotteryProperties properties) {
        this.properties = properties;
        if (properties.getRisk().getBlockedCountries() != null) {
            properties.getRisk().getBlockedCountries().stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .forEach(blockedCountryCodes::add);
        }
    }

    @PostConstruct
    void initDatabaseReader() {
        if (!properties.getRisk().isGeoIpEnabled()) {
            log.info("GeoIP2 地區封鎖功能已透過設定停用");
            return;
        }
        String configuredPath = properties.getRisk().getGeoIpDbPath();
        try {
            if (configuredPath != null && !configuredPath.isBlank()) {
                Path external = Path.of(configuredPath);
                if (Files.isRegularFile(external)) {
                    try (InputStream is = Files.newInputStream(external)) {
                        this.databaseReader = new DatabaseReader.Builder(is).build();
                        log.info("成功從外部路徑載入 GeoIP2 資料庫: {}", configuredPath);
                        return;
                    }
                }
            }
            ClassPathResource classpathDb = new ClassPathResource("GeoLite2-Country.mmdb");
            if (classpathDb.exists()) {
                try (InputStream is = classpathDb.getInputStream()) {
                    this.databaseReader = new DatabaseReader.Builder(is).build();
                    log.info("成功從 classpath 載入 GeoLite2-Country.mmdb");
                    return;
                }
            }
            log.info("未偵測到 GeoLite2 .mmdb 檔案（可透過 GEOIP_DB_PATH 掛載），GeoIP2 查詢將處於降級放行模式");
        } catch (IOException ex) {
            log.warn("載入 GeoIP2 資料庫失敗，將降級為放行模式避免影響主服務啟動: {}", ex.getMessage());
        }
    }

    @PreDestroy
    void closeReader() {
        if (databaseReader != null) {
            try {
                databaseReader.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * 解析 IP 對應之 ISO 國家代碼（如 {@code TW}、{@code US}）。內網或未知 IP 回傳 empty。
     */
    public Optional<String> resolveCountryCode(String ip) {
        if (ip == null || ip.isBlank() || isInternalOrLocalIp(ip)) {
            return Optional.empty();
        }
        DatabaseReader reader = this.databaseReader;
        if (reader == null) {
            return Optional.empty();
        }
        try {
            InetAddress address = InetAddress.getByName(ip);
            String isoCode = reader.country(address).getCountry().getIsoCode();
            return Optional.ofNullable(isoCode).map(s -> s.toUpperCase(Locale.ROOT));
        } catch (AddressNotFoundException ex) {
            return Optional.empty();
        } catch (Exception ex) {
            log.debug("GeoIP2 解析 IP {} 失敗: {}", ip, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 檢查指定 IP 是否落入目前封鎖國別清單。
     */
    public boolean isBlockedRegion(String ip) {
        if (!properties.getRisk().isGeoIpEnabled() || blockedCountryCodes.isEmpty()) {
            return false;
        }
        return resolveCountryCode(ip)
                .map(blockedCountryCodes::contains)
                .orElse(false);
    }

    /**
     * 檢查指定 ISO 國家代碼是否被封鎖（便於 Admin 動態驗證與單元測試）。
     */
    public boolean isCountryBlocked(String countryCode) {
        if (countryCode == null || countryCode.isBlank()) {
            return false;
        }
        return blockedCountryCodes.contains(countryCode.trim().toUpperCase(Locale.ROOT));
    }

    public Set<String> getBlockedCountries() {
        return Set.copyOf(blockedCountryCodes);
    }

    public Set<String> replaceBlockedCountries(Set<String> newCountries) {
        blockedCountryCodes.clear();
        if (newCountries != null) {
            Set<String> normalized = newCountries.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .map(s -> s.trim().toUpperCase(Locale.ROOT))
                    .collect(Collectors.toSet());
            blockedCountryCodes.addAll(normalized);
        }
        return Set.copyOf(blockedCountryCodes);
    }

    private boolean isInternalOrLocalIp(String ip) {
        try {
            InetAddress addr = InetAddress.getByName(ip);
            return addr.isAnyLocalAddress()
                    || addr.isLoopbackAddress()
                    || addr.isSiteLocalAddress()
                    || addr.isLinkLocalAddress();
        } catch (Exception ex) {
            return false;
        }
    }
}
