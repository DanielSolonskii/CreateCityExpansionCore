package dev.createserver.bot;
import com.sun.net.httpserver.HttpServer;
import java.net.*;import java.net.http.*;import java.nio.charset.StandardCharsets;import java.util.*;import java.io.IOException;
import org.junit.jupiter.api.*;import static org.assertj.core.api.Assertions.*;
class ServerPanelTest {
    HttpServer server;BackendClient backend;String response;int code=200;List<String> calls=new ArrayList<>();
    @BeforeEach void setup()throws Exception{
        response="{\"state\":\"ONLINE\",\"playerCount\":2,\"maxPlayers\":15,\"uptimeSeconds\":120,\"minecraftVersion\":\"1.21.1\",\"ccecVersion\":\"1.0.1\",\"serverVersion\":\"NeoForge 21.1.251\"}";
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/",exchange->{calls.add(exchange.getRequestURI().toString());byte[] bytes=response.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(code,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();});server.start();
        backend=new BackendClient(URI.create("http://127.0.0.1:"+server.getAddress().getPort()),"fake-service-secret",HttpClient.newHttpClient());
    }
    @AfterEach void stop(){server.stop(0);}
    @Test void homeSummaryUsesFreshCountsAndAdminRefreshHasCorrectCallbackPrefix()throws Exception{
        assertThat(ServerPanel.summary(backend)).isEqualTo("🟢 Сервер онлайн · 2 / 15 игроков");
        response="{\"state\":\"UNKNOWN\",\"playerCount\":9,\"maxPlayers\":15}";
        assertThat(ServerPanel.summary(backend)).contains("Нет свежих данных").doesNotContain("9 / 15");
        response="{\"status\":{\"state\":\"ONLINE\"},\"players\":[]}";
        assertThat(ServerPanel.page(backend,111L).keyboard().getFirst().getFirst().get("callback_data")).isEqualTo("admin:stats");
        assertThat(ServerPanel.players(backend,111).keyboard().getFirst().getFirst().get("callback_data")).isEqualTo("admin:players");
    }
    @Test void ordinaryServerPageContainsRealCountsNotPlayerNames() throws Exception {
        String status = response;
        String players = "\"players\":[{\"username\":\"engineer\"},{\"username\":\"builder\"}]";
        response = status.substring(0, status.length() - 1) + "," + players + "}";
        var page = ServerPanel.page(backend, null);
        assertThat(page.text()).contains("2 из 15", "Свободных мест: 13", "13%", "Minecraft 1.21.1")
                .doesNotContain("Текущие игроки", "engineer", "builder", "NeoForge", "CCEC");
        assertThat(calls).containsExactly("/api/internal/bridge/status");

        response = "{\"status\":" + status + "," + players + "}";
        var admin = ServerPanel.page(backend, 111L);
        assertThat(admin.text()).contains("2 / 15", "Minecraft: 1.21.1", "CCEC: 1.0.1",
                "NeoForge 21.1.251", "Текущие игроки", "engineer", "builder");
        assertThat(calls).containsExactly("/api/internal/bridge/status", "/api/internal/bridge/admin?telegramUserId=111");
    }
    @Test void unknownDoesNotDisplayStaleCounts()throws Exception{response="{\"state\":\"UNKNOWN\",\"playerCount\":9,\"maxPlayers\":15}";assertThat(ServerPanel.page(backend,null).text()).contains("Нет свежих данных").doesNotContain("9 / 15");}
    @Test void adminStatsAndPlayersUseProtectedRoute()throws Exception{response="{\"status\":{\"state\":\"ONLINE\",\"playerCount\":1,\"maxPlayers\":15},\"players\":[{\"username\":\"engineer\"}],\"events24h\":6,\"sessions\":2,\"playtimeSeconds\":180}";var page=ServerPanel.page(backend,111L);assertThat(page.text()).contains("engineer","24 ч: 6","Сессии: 2");assertThat(calls.getFirst()).contains("telegramUserId=111");}
    @Test void forgedAdminStatsCallbackNeverCallsBackend()throws Exception{var panel=new ReportAdminPanel(Set.of(111L),backend,null);assertThatThrownBy(()->panel.page(222,"admin:stats","callback")).isInstanceOf(IOException.class);assertThat(calls).isEmpty();}
    @Test void backendFailureIsNotReportedAsOffline(){code=503;assertThatThrownBy(()->ServerPanel.page(backend,null)).isInstanceOf(IOException.class);}
    @Test void separatePlayerScreenAndAdminDenial()throws Exception{response="{\"status\":{\"state\":\"ONLINE\"},\"players\":[{\"username\":\"engineer\"}]}";assertThat(ServerPanel.players(backend,111).text()).contains("👥 Игроки","engineer");calls.clear();assertThatThrownBy(()->new ReportAdminPanel(Set.of(111L),backend,null).page(222,"admin:players","callback")).isInstanceOf(IOException.class);assertThat(calls).isEmpty();}

    @Test void reminderIsOfferedOnlyForAnExplicitShutdownAndExplainsEligibility() throws Exception {
        response = "{\"state\":\"OFFLINE\"}";
        var offline = ServerPanel.page(backend, null);
        assertThat(offline.text()).contains("активным аккаунтом", "одно уведомление");
        assertThat(offline.keyboard().toString()).contains("support:availability:on");
        response = "{\"state\":\"UNKNOWN\"}";
        assertThat(ServerPanel.page(backend, null).keyboard().toString()).doesNotContain("support:availability");
    }

    @Test void completeAdminRosterFitsOneMessageWhileStatsOfferAShortcut() throws Exception {
        var players = new ArrayList<String>();
        for (int i = 0; i < 100; i++) players.add("{\"username\":\"" + "a".repeat(30) + "%02d".formatted(i) + "\"}");
        response = "{\"status\":{\"state\":\"ONLINE\"},\"players\":[" + String.join(",", players) + "]}";
        var stats = ServerPanel.page(backend, 111L);
        assertThat(stats.text()).contains("ещё 70").doesNotContain("0 / 0", "a".repeat(30) + "99");
        assertThat(stats.keyboard().toString()).contains("admin:players");
        var roster = ServerPanel.players(backend, 111);
        assertThat(roster.text()).contains("В игре: 100", "a".repeat(30) + "99").hasSizeLessThan(3800);
        response = response.replace("ONLINE", "UNKNOWN");
        assertThat(ServerPanel.page(backend, 111L).text()).doesNotContain("a".repeat(30));
        assertThat(ServerPanel.players(backend, 111).text()).doesNotContain("a".repeat(30));
    }
}
