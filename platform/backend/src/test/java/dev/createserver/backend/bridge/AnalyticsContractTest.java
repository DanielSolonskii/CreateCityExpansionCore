package dev.createserver.backend.bridge;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnalyticsContractTest {
    private boolean valid(String type, String payload) {
        assertTrue(BridgeService.TYPES.contains(type));
        boolean server = type.equals("SERVER_PERF") || type.equals("SERVER_LOAD") || type.equals("MARKET_STATE") ||
            type.equals("ECONOMY_TOTALS") || type.equals("WEALTH_DISTRIBUTION");
        return AnalyticsContract.server(new BridgeService.Event(UUID.randomUUID(),new UUID(0,0),type,
            server ? null : UUID.randomUUID(),payload,Instant.now(),0));
    }
    @Test void boundedServerEvents() {
        assertTrue(valid("SERVER_PERF","200:10:35:47:2200:-1:4:50:200"));
        assertTrue(valid("SERVER_LOAD","20:4:-1:-1:500:7:135:-1:-1"));
        assertFalse(valid("SERVER_LOAD","20:4:-2:-1:500:7:135:-1:-1"));
        assertTrue(valid("CITY_PLOT_RELEASED","-5:34"));
        assertTrue(valid("ACTIVITY_WINDOW","200:10:80:10"));
        assertFalse(valid("ACTIVITY_WINDOW","250:60:0:0"));
        assertTrue(valid("INTEREST_TIME","20:0:0:0:0:0:0:0:0:0:0:0:0:0:280"));
        assertTrue(valid("REGION_TIME","nether:-5:5:21"));
        assertTrue(valid("REGION_TIME","overworld:5:-8:129:building:115:0"));
        assertTrue(valid("WEALTH_DISTRIBUTION","20:310:400:2350"));
        assertFalse(valid("WEALTH_DISTRIBUTION","19:310:400:2350"));
        assertFalse(valid("REGION_TIME","nether:1:2:400"));
        assertTrue(valid("TRADE","BUY:2:15:create:shaft"));
        assertFalse(valid("TRADE","BUY:2:9999999999999999999:create:shaft"));
        assertTrue(valid("CLIENT_PERF","l.23:p.52:s.2:t.1:h.1234:m.4096:f.600"));
        assertFalse(valid("CLIENT_PERF","user supplied text"));
    }
    @Test void controlledClientCodes() {
        assertTrue(AnalyticsContract.launcher(new TelemetryV2Service.Event(null,null,"LAUNCH_CONFIG","WINDOWS_MAJOR",11,1,0,"1")));
        assertFalse(AnalyticsContract.launcher(new TelemetryV2Service.Event(null,null,"LAUNCH_CONFIG","GPU_FAMILY",777,1,0,"1")));
        assertTrue(AnalyticsContract.launcher(new TelemetryV2Service.Event(null,null,"LAUNCH_STAGE","MODS_READY",32000,32000,0,"1")));
        assertFalse(AnalyticsContract.launcher(new TelemetryV2Service.Event(null,null,"LAUNCH_STAGE","PLAYER_NAME",1,1,0,"1")));
        assertFalse(AnalyticsContract.launcher(new TelemetryV2Service.Event(null,null,"LAUNCH_CONFIG","RAM_GB",99999,0,0,"1")));
    }
}
