package com.freightflow.tenancy;

import com.freightflow.common.Current;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {
    private final TenantService tenants;

    public SettingsController(TenantService tenants) { this.tenants = tenants; }

    @GetMapping
    public Map<String, Object> get() {
        long t = Current.tenantId();
        return Map.of("tenant", tenants.tenant(t), "settings", tenants.settings(t));
    }

    @PutMapping
    public Map<String, Object> put(@RequestBody TenantService.SettingsUpdate u) {
        tenants.update(u);
        return get();
    }

    public record Credentials(String username, String password) {}

    @PutMapping("/gsp-credentials")
    public Map<String, Object> credentials(@RequestBody Credentials c) {
        tenants.setGspCredentials(c.username(), c.password());
        return Map.of("supplied", true);
    }
}
