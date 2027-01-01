package dev.createserver.bot;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class BotTest {
    private HttpServer backend;
    private HttpServer telegram;
    private final List<String> backendBodies = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    private final List<String> edits = new ArrayList<>();
    private final List<String> answers = new ArrayList<>();
    private final List<String> retired = new ArrayList<>();
    private int cleanupStatus = 200;
    private int sendStatus = 200;
    private int lookupStatus = 404;
    private String accountStatus = "ACTIVE";
    private String accountBody;
    private int editStatus = 200;
    private String editError = "message to edit not found";
    private final JsonMapper json = JsonMapper.builder().build();
    private final String token = "a".repeat(43);
    private int prepareStatus = 200;
    private int acceptStatus = 200;
    private int deviceStatus = 200;
    private int companionStatus = 200;
    private boolean news = true;
    private final String deviceId = "12345678-1234-1234-1234-123456789abc";

    @Test void visibleButtonsLeadToTheirSectionsEvenWithoutMiniApp() throws Exception {
        var h = handler();
        incoming(h, "/start", 10);
        var guest = json.readTree(messages.getLast()).path("reply_markup").path("keyboard");
        var sections = Map.of("📥 Скачать лаунчер", "Windows (x64)", "🔑 У меня есть код", "Код регистрации",
            "🌍 Сервер", "Сервер RE:CREATED", "💬 Помощь", "Чем помочь?", "👤 Мой профиль", "engineer",
            "🏙 Города", "Мои города", "🔔 Уведомления", "support:availability");
        Set<String> visited = new HashSet<>();
        for (int status : List.of(404, 200)) {
            lookupStatus = status;
            incoming(h, "/menu", 11 + visited.size());
            var rows = json.readTree(messages.getLast()).path("reply_markup").path("keyboard");
            if (status == 404) assertThat(rows).isEqualTo(guest);
            assertThat(rows.size()).isEqualTo(status == 404 ? 2 : 3);
            for (var row : rows) {
                assertThat(row.size()).isEqualTo(2);
                for (var button : row) {
                    var label = button.path("text").asText();
                    assertThat(sections).containsKey(label);
                    visited.add(label);
                    incoming(h, label, 30 + messages.size());
                    assertThat(messages.getLast()).contains(sections.get(label)).doesNotContain("Не понял", "web_app");
                }
            }
        }
        assertThat(visited).isEqualTo(sections.keySet());
        assertThat(backendBodies).isEmpty();
    }

    @Test void invalidCodeCommandDoesNotSendArbitraryTextToBackendOrRepeatItInChat() throws Exception {
        var h = handler();
        incoming(h, "/code@create_test_bot secret-password", 15);
        assertThat(messages.getLast()).contains("Проверьте код", "menu:v1:help_code").doesNotContain("secret-password");
        assertThat(backendBodies).isEmpty();
        incoming(h, "/code abcdefghjk", 16);
        assertThat(backendBodies).singleElement().asString().contains("abcdefghjk");
        navigate(h, "verify:" + token, 2);
        assertThat(edits.getLast()).contains("Аккаунт подтверждён", "menu:v1:launcher", "menu:v1:home")
            .doesNotContain(token, "verify:");
    }

    @Test void availabilityNoticeOpensServerWithoutAdoptingTheNoticeAsMenu() throws Exception {
        var h = handler();
        incoming(h, "/menu", 15);
        navigate(h, "menu:v1:server", 99);
        var edit = json.readTree(edits.getLast());
        assertThat(edit.path("message_id").asLong()).isEqualTo(1);
        assertThat(edit.path("text").asText()).contains("Сервер RE:CREATED").doesNotContain("Добро пожаловать");
        assertThat(backendBodies).isEmpty();
    }

    @Test void invisibleSupportPromptCannotTurnTheNextMessageIntoATicket() throws Exception {
        var h = handler();
        incoming(h, "/menu", 14);
        editStatus = 500;
        assertThatThrownBy(() -> navigate(h, "support:new:login", 1)).isInstanceOf(java.io.IOException.class);
        editStatus = 200;
        incoming(h, "Обычное сообщение", 15);
        assertThat(messages.getLast()).contains("Не понял сообщение").doesNotContain("обращение", "отправку");
    }

    @Test void menuLabelsAndCodesAreNeverSentToAPlayer() throws Exception {
        backend.createContext("/api/internal/community/action", exchange -> {
            backendBodies.add("unexpected community action");
            exchange.sendResponseHeaders(400, -1);
            exchange.close();
        });
        var h = handler();
        for (String label : List.of("  📥 Скачать лаунчер  ", "📥 Скачать игру", "💬 Нужна помощь", "💬 Помощь")) {
            navigate(h, "community:reply:" + deviceId, 1);
            incoming(h, label, messages.size() + 10);
            assertThat(messages.getLast()).contains(label.contains("Скачать") ? "Windows (x64)" : "Чем помочь?");
        }
        assertThat(backendBodies).isEmpty();
        navigate(h, "community:reply:" + deviceId, 1);
        incoming(h, "ABCDE-FGHJK", 50);
        assertThat(backendBodies).singleElement().asString().contains("verificationCode");
    }

    @Test void communityReplyKeepsInputAfterMultilineTextAndAcceptsOneCorrectedMessage() throws Exception {
        backend.createContext("/api/internal/community/action", exchange -> {
            backendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] data = json.writeValueAsBytes(Map.of("status", "QUEUED"));
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        var h = handler();
        navigate(h, "community:reply:" + deviceId, 1);
        incoming(h, "первая\\nвторая", 15);
        assertThat(messages.getLast()).contains("одну строку");
        assertThat(backendBodies).isEmpty();
        incoming(h, "Ответ игроку", 16);
        assertThat(messages.getLast()).contains("Запрос в очереди").doesNotContain("QUEUED");
        incoming(h, "Обычное сообщение", 17);
        assertThat(backendBodies).singleElement().asString().contains("Ответ игроку");
    }

    @Test void fullSupportThreadDoesNotAcceptRepliesEvenFromOlderButtons() throws Exception {
        var requests = new ArrayList<String>();
        backend.createContext("/api/internal/support/", exchange -> {
            requests.add(exchange.getRequestMethod());
            var line = Map.of("authorRole", "PLAYER", "createdAt", "2026-01-01T00:00:00Z", "text", "Вопрос");
            var detail = Map.of("ticket", Map.of("id", deviceId, "username", "engineer", "status", "IN_PROGRESS"),
                "messages", Collections.nCopies(30, line));
            byte[] data = json.writeValueAsBytes(detail);
            exchange.sendResponseHeaders(200, data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        var panel = new BotSupportPanel(Set.of(111L), backendClient(), telegramClient());
        for (String action : List.of("ticket:", "reply:", "admin_ticket:", "admin_reply:", "admin_close:")) {
            long actor = action.startsWith("admin") ? 111L : 123L;
            var page = panel.page(actor, "support:" + action + deviceId);
            assertThat(page.text()).contains("30 сообщений");
            assertThat(page.keyboard().toString()).doesNotContain("support:reply:", "support:admin_reply:", "support:admin_close:");
            if (actor == 123L) assertThat(page.keyboard().toString()).contains("support:new", "← Поддержка");
            assertThat(panel.message(actor, 7L, json.readTree("{\"text\":\"Ещё вопрос\"}"))).isNull();
        }
        assertThat(requests).hasSize(5).containsOnly("GET");
    }

    @BeforeEach
    void startFakes() throws Exception {
        backend = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        backend.createContext("/api/internal/telegram/companion/123456789012", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            Object result;
            if(exchange.getRequestURI().getPath().endsWith("/preferences")){
                if(exchange.getRequestMethod().equals("POST")){
                    String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    backendBodies.add(body);var patch=json.readTree(body);
                    if(patch.path("field").asText().equals("news"))news=patch.path("enabled").asBoolean();
                }
                result=Map.of("news",news,"maintenance",true,"reports",true);
            }else result=Map.of("account",Map.of("username","engineer","about","","cityState","UNKNOWN","cities",List.of(),"reports",List.of(),"devices",List.of()),"onlineState","UNKNOWN","minecraftLinked",true);
            byte[] body=json.writeValueAsBytes(result);
            exchange.sendResponseHeaders(companionStatus,body.length);exchange.getResponseBody().write(body);exchange.close();
        });
        backend.createContext("/api/internal/bridge/status", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            byte[] body="{\"state\":\"UNKNOWN\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });
        backend.createContext("/api/internal/devices", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            String path = exchange.getRequestURI().getPath();
            backendBodies.add(path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Object result = path.endsWith("/preview") ? Map.of("deviceId",deviceId,"username","engineer","label","Windows PC")
                : List.of(Map.of("deviceId",deviceId,"label","Windows PC","state","TRUSTED"));
            boolean mutation = path.endsWith("/approve") || path.endsWith("/revoke");
            if (mutation && deviceStatus == 200) exchange.sendResponseHeaders(204,-1);
            else { byte[] body=json.writeValueAsBytes(result); exchange.sendResponseHeaders(deviceStatus,body.length); exchange.getResponseBody().write(body); }
            exchange.close();
        });
        backend.createContext("/api/internal/telegram/accept", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            backendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(acceptStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        backend.createContext("/api/internal/telegram/prepare", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            backendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = json.writeValueAsBytes(Map.of("confirmationToken", token, "username", "engineer"));
            exchange.sendResponseHeaders(prepareStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        backend.createContext("/api/internal/telegram/users/123456789012", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            byte[] body = (accountBody == null ? "{\"platformUserId\":\"12345678-1234-1234-1234-123456789012\",\"username\":\"engineer\",\"status\":\"" + accountStatus + "\"}" : accountBody).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(lookupStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        telegram = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        telegram.createContext("/editMessageReplyMarkup", exchange -> {
            retired.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = json.writeValueAsBytes(Map.of("ok", cleanupStatus == 200, "result", true));
            exchange.sendResponseHeaders(cleanupStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        telegram.createContext("/sendMessage", exchange -> {
            messages.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = ("{\"ok\":" + (sendStatus == 200) + ",\"result\":{\"message_id\":" + messages.size() + "}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(sendStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        telegram.createContext("/editMessageText", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            edits.add(request);
            byte[] body = json.writeValueAsBytes(editStatus == 200 ? Map.of("ok", true, "result", Map.of())
                : Map.of("ok", false, "description", editError));
            exchange.sendResponseHeaders(editStatus, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        telegram.createContext("/getUpdates", exchange -> {
            String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(request).contains("\"offset\":42", "\"timeout\":30", "message", "callback_query");
            byte[] body = "{\"ok\":true,\"result\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        telegram.createContext("/answerCallbackQuery", exchange -> {
            answers.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"ok\":true,\"result\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        backend.start(); telegram.start();
    }

    @AfterEach
    void stopFakes() { backend.stop(0); telegram.stop(0); }

    private BackendClient backendClient() {
        return new BackendClient(URI.create("http://127.0.0.1:" + backend.getAddress().getPort()),
                "fake-service-secret", HttpClient.newHttpClient());
    }
    private TelegramClient telegramClient() {
        return new TelegramClient(URI.create("http://127.0.0.1:" + telegram.getAddress().getPort() + "/"),
                BotHttpClients.telegram(ProxyConfiguration.fromEnvironment(Map.of())));
    }
    private BotHandler handler() {
        return new BotHandler("create_test_bot", "https://example.com/launcher", backendClient(), telegramClient());
    }
    private String update(String command, String type) {
        return "{\"update_id\":1,\"message\":{\"chat\":{\"id\":123456789012,\"type\":\"" + type +
                "\"},\"from\":{\"id\":123456789012,\"is_bot\":false},\"text\":\"" + command + "\"}}";
    }

    @Test
    void parsesOnlyStartAndCorrectBotWithValidDeepLinkToken() {
        assertThat(StartCommand.parse("/start", "create_test_bot").orElseThrow().registrationToken()).isNull();
        assertThat(StartCommand.parse("/start@create_test_bot " + token, "create_test_bot")).isPresent();
        assertThat(StartCommand.parse("/start@other_bot " + token, "create_test_bot")).isEmpty();
        assertThat(StartCommand.parse("/start invalid token", "create_test_bot")).isEmpty();
        assertThat(StartCommand.parse("/help", "create_test_bot")).isEmpty();
        assertThat(new StartCommand(token).toString()).doesNotContain(token);
    }
    @Test
    void passwordResetLinkUsesThePrivateTelegramSenderAndShowsTheCode() throws Exception {
        backend.createContext("/api/internal/telegram/password-reset/code", exchange -> {
            assertThat(exchange.getRequestHeaders().getFirst("X-Bot-Service-Secret")).isEqualTo("fake-service-secret");
            backendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = json.writeValueAsBytes(Map.of("code", "AB123-ABC45", "username", "engineer"));
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        var handler = handler();
        handler.handle(json.readTree(update("/start pw_" + token, "group")));
        assertThat(backendBodies).isEmpty();
        handler.handle(json.readTree(update("/start pw_" + token, "private")));
        assertThat(backendBodies).singleElement().asString().contains("\"telegramUserId\":123456789012", token);
        assertThat(messages.getLast()).contains("AB123-ABC45", "engineer").doesNotContain(token);
    }

    private String deviceCallback(String action, long sender) {
        return "{\"callback_query\":{\"id\":\"device-test\",\"data\":\""+action+":"+deviceId+
            "\",\"from\":{\"id\":"+sender+",\"is_bot\":false},\"message\":{\"message_id\":1,\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}";
    }
    @Test void deviceQrNeedsExplicitNumericOwnerConfirmation() throws Exception {
        handler().handle(json.readTree(update("/start d_"+token,"private")));
        assertThat(backendBodies.getFirst()).contains("/preview","\"telegramUserId\":123456789012",token).doesNotContain("/approve");
        assertThat(messages.getLast()).contains("Подтвердить устройство","engineer","Windows PC").doesNotContain(token);
        handler().handle(json.readTree(deviceCallback("trust",42)));
        assertThat(backendBodies).hasSize(1);
        handler().handle(json.readTree(deviceCallback("trust",123456789012L)));
        assertThat(backendBodies.getLast()).contains("/approve","\"telegramUserId\":123456789012");
        assertThat(edits.getLast()).contains("Устройство подтверждено");
    }
    @Test void deviceRevocationHasConfirmationAndBackendFailureIsSafe() throws Exception {
        handler().handle(json.readTree(deviceCallback("drop",123456789012L)));
        assertThat(backendBodies.getLast()).contains("/telegram/123456789012");
        assertThat(edits.getLast()).contains("Отозвать устройство", "Устройство: Windows PC");
        handler().handle(json.readTree(deviceCallback("revoke",123456789012L)));
        assertThat(backendBodies.getLast()).contains("/revoke");
        assertThat(edits.getLast()).contains("Доверие устройству отозвано");
        deviceStatus=404;
        handler().handle(json.readTree(update("/start d_"+token,"private")));
        assertThat(messages.getLast()).contains("Не удалось открыть запрос", "Запросите свежий QR")
                .doesNotContain(token, "404", "fake-service-secret", "trust:", "Устройство подтверждено");
    }

    @Test
    void welcomeContainsServerDescriptionAndLauncherButtonWithoutBackendMutation() throws Exception {
        handler().handle(json.readTree(update("/start", "private")));
        assertThat(messages).hasSize(1);
        var welcome = json.readTree(messages.getFirst());
        assertThat(welcome.path("text").asText()).contains("RE:CREATED", "Мир городов");
        var controls = welcome.path("reply_markup");
        assertThat(controls.path("is_persistent").asBoolean()).isTrue();
        assertThat(controls.path("keyboard").size()).isEqualTo(2);
        assertThat(controls.path("keyboard").toString()).contains("Скачать лаунчер", "У меня есть код", "Помощь", "Сервер");
        assertThat(controls.has("inline_keyboard")).isFalse();
        assertThat(backendBodies).isEmpty();
    }

    @Test
    void guestRegistrationOffersWebsiteForMacAndLauncherForWindows() {
        for (String action : List.of("home", "help", "help_access", "help_start", "code", "launcher_windows", "launcher_macos")) {
            var page = BotPage.render(action, null, "https://example.com/win", "https://example.com/mac");
            assertThat(page.toString().toLowerCase()).doesNotContain("альфа-ключ");
            if (!action.equals("code") && !action.equals("help")) assertThat(page.text()).contains("https://recreated.ru/");
            if (action.equals("home")) assertThat(page.text()).contains("в лаунчере для Windows", "На Mac используйте сайт");
            if (action.equals("launcher_macos")) assertThat(page.text()).doesNotContain("или в лаунчере");
        }
    }

    @Test
    void verificationUsesNumericUpdateAuthorAndNullableUsernameViaAuthenticatedBackendHttp() throws Exception {
        handler().handle(json.readTree(update("/start " + token, "private")));
        assertThat(backendBodies).hasSize(1);
        var sent = json.readTree(backendBodies.getFirst());
        assertThat(sent.path("telegramUserId").asLong()).isEqualTo(123456789012L);
        assertThat(sent.path("telegramUsername").isMissingNode()).isTrue();
        assertThat(sent.path("registrationToken").asText()).isEqualTo(token);
        assertThat(messages.getFirst()).contains("Подтвердить регистрацию", "verify:", "engineer", "на сайте или в лаунчере")
                .doesNotContain("регистрация завершена");
    }

    @Test
    void phoneCodePreparesAndButtonAloneConfirmsWithNumericAuthor() throws Exception {
        handler().handle(json.readTree(update("/code ABCDE-FGHJK", "private")));
        var prepared = json.readTree(backendBodies.getFirst());
        assertThat(prepared.path("verificationCode").asText()).isEqualTo("ABCDE-FGHJK");
        assertThat(prepared.path("registrationToken").isNull()).isTrue();
        handler().handle(json.readTree("{\"callback_query\":{\"id\":\"callback-1\",\"data\":\"verify:" + token +
            "\",\"from\":{\"id\":123456789012,\"is_bot\":false},\"message\":{\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}"));
        var accepted = json.readTree(backendBodies.getLast());
        assertThat(accepted.path("telegramUserId").asLong()).isEqualTo(123456789012L);
        assertThat(accepted.path("telegramUsername").isNull()).isTrue();
        assertThat(accepted.path("confirmationToken").asText()).isEqualTo(token);
        assertThat(messages.getLast()).contains("Аккаунт подтверждён", "Вернитесь в окно регистрации на сайте или в лаунчере")
                .doesNotContain(token, "verify:", "ABCDE-FGHJK");
    }

    @Test
    void rateLimitAndExpiredCodeAreSafeRepliesWithoutRetryException() throws Exception {
        prepareStatus = 429;
        handler().handle(json.readTree(update("/code ABCDE-FGHJK", "private")));
        assertThat(messages.getLast()).contains("Слишком много попыток").doesNotContain("ABCDE-FGHJK");
        prepareStatus = 400;
        handler().handle(json.readTree(update("/code ABCDE-FGHJK", "private")));
        assertThat(messages.getLast()).contains("Код или ссылка уже не действуют", "Запросите свежий QR или код")
                .doesNotContain("ABCDE-FGHJK", "verify:", "Аккаунт подтверждён");
    }
    @Test
    void callbackReplayAndDuplicateIdentityHaveSafePhoneReplies() throws Exception {
        String callback = "{\"callback_query\":{\"id\":\"callback-1\",\"data\":\"verify:" + token +
            "\",\"from\":{\"id\":123456789012,\"is_bot\":false},\"message\":{\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}";
        acceptStatus = 400;
        handler().handle(json.readTree(callback));
        assertThat(messages.getLast()).contains("Код уже не действует", "Код истёк или уже использован").doesNotContain(token);
        acceptStatus = 409;
        handler().handle(json.readTree(callback));
        assertThat(messages.getLast()).contains("Подтверждение недоступно", "Проверьте состояние регистрации").doesNotContain(token);
        assertThat(messages).allSatisfy(message -> assertThat(message)
                .doesNotContain("Аккаунт подтверждён", "нажмите «Играть»", "verify:"));
    }
    @Test
    void forwardedMessagesAndMismatchedCallbackSenderCannotMutateAccount() throws Exception {
        String forwarded = update("/start " + token, "private").replace("\"text\":", "\"forward_origin\":{},\"text\":");
        handler().handle(json.readTree(forwarded));
        handler().handle(json.readTree("{\"callback_query\":{\"id\":\"callback-1\",\"data\":\"verify:" + token +
            "\",\"from\":{\"id\":987654321,\"is_bot\":false},\"message\":{\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}"));
        assertThat(backendBodies).isEmpty();
    }
    @Test
    void bareCodeAndPromptDoNotRequireDesktopOrBotConversationState() throws Exception {
        handler().handle(json.readTree(update("/code", "private")));
        assertThat(backendBodies).isEmpty();
        handler().handle(json.readTree(update("abcde-fghjk", "private")));
        assertThat(json.readTree(backendBodies.getFirst()).path("verificationCode").asText()).isEqualTo("abcde-fghjk");
        assertThat(messages.getLast()).contains("Подтвердить регистрацию");
    }

    @Test
    void groupAndBotSendersCannotConfirm() throws Exception {
        handler().handle(json.readTree(update("/start " + token, "group")));
        handler().handle(json.readTree(update("/start " + token, "private").replace("\"is_bot\":false", "\"is_bot\":true")));
        assertThat(backendBodies).isEmpty();
    }

    @Test
    void pollingAndLinkedUserLookupWorkAgainstFakeHttp() throws Exception {
        lookupStatus = 200;
        assertThat(telegramClient().updates(42).isArray()).isTrue();
        assertThat(backendClient().linkedUser(123456789012L)).isEqualTo(200);
    }

    private void navigate(BotHandler handler, String data, long messageId) throws Exception {
        handler.handle(json.readTree("{\"callback_query\":{\"id\":\"nav-1\",\"data\":\"" + data +
            "\",\"from\":{\"id\":123456789012,\"is_bot\":false},\"message\":{\"message_id\":" + messageId +
            ",\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}"));
    }
    @Test void devicePreviewAndRegistrationPreviewDoNotCreateMessageChains()throws Exception {
        var handler=handler();handler.handle(json.readTree(update("/start","private")));
        handler.handle(json.readTree(update("/start d_"+token,"private")));
        assertThat(edits.getLast()).contains("Подтвердить устройство");
        handler.handle(json.readTree(update("/code ABCDE-FGHJK","private")));
        assertThat(edits.getLast()).contains("Подтвердить регистрацию");
        assertThat(messages).hasSize(1);assertThat(edits).hasSize(2);
    }
    @Test void htmlFormattingNeverInterpretsDynamicMarkup(){
        var page=new BotPage("RE:CREATED\n\n<a href='bad'>player</a> & <b>report</b>",List.of());
        assertThat(page.html()).startsWith("<b>RE:CREATED</b>").contains("&lt;a","&amp;","&lt;b&gt;report").doesNotContain("<a ","<b>report");
    }

    @Test
    void linkedMenuAndAllNavigationEditOneMessageWithoutMutations() throws Exception {
        lookupStatus = 200;
        var handler = new BotHandler("create_test_bot", "https://example.com/launcher", null,
                backendClient(), telegramClient(), Set.of(), "https://example.com/mini/");
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages.getFirst()).contains("Мой профиль", "Сервер", "Скачать лаунчер", "Помощь", "🏙 Города", "Уведомления")
            .doesNotContain("У меня есть код", "Мои города", "Обновить");
        navigate(handler, "menu:v1:account", 1);
        assertThat(edits.getLast()).contains("👤 engineer", "Нет свежих данных", "menu:v1:cities", "menu:v1:devices")
                .doesNotContain("password", "platformUserId", "Ещё нет игрового профиля");
        var buttons = json.readTree(edits.getLast()).path("reply_markup").path("inline_keyboard");
        assertThat(buttons.path(0).path(0).path("web_app").path("url").asText()).isEqualTo("https://example.com/mini/");
        navigate(handler, "menu:v1:server", 1);
        assertThat(edits.getLast()).contains("Нет свежих данных").doesNotContain("25565", "Игроков: 0", "онлайн");
        navigate(handler, "menu:v1:notifications", 1);
        assertThat(edits.getLast()).contains("Настройки общие с Mini App", "Новости · вкл.", "menu:v1:pref:news:off")
            .containsOnlyOnce("support:availability");
        navigate(handler, "menu:v1:launcher", 1);
        assertThat(edits.getLast()).contains("Windows (x64)", "← Главное меню", "https://example.com/launcher");
        navigate(handler, "menu:v1:launcher_windows", 1);
        assertThat(edits.getLast()).contains("https://example.com/launcher");
        navigate(handler, "menu:v1:help", 1);
        assertThat(edits.getLast()).contains("Не получается войти", "Код или QR", "menu:v1:help_code", "support:home");
        navigate(handler, "menu:v1:home", 1);
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages).hasSize(1);
        assertThat(edits).hasSize(8).allMatch(edit -> json.readTree(edit).path("message_id").asLong() == 1);
        assertThat(backendBodies).isEmpty();
    }

    @Test
    void unlinkedNavigationCodeAndUnknownCommandsRemainCompact() throws Exception {
        var handler = handler();
        handler.handle(json.readTree(update("/start", "private")));
        navigate(handler, "menu:v1:code", 1);
        assertThat(edits.getLast()).contains("короткий код", "отсканировать QR", "вернитесь в окно регистрации");
        navigate(handler, "menu:v1:account", 1);
        assertThat(edits.getLast()).doesNotContain("Имя: engineer", "Аккаунт").contains("Создайте аккаунт");
        handler.handle(json.readTree(update("/unknown secret", "private")));
        assertThat(edits.getLast()).contains("Не понял сообщение").doesNotContain("secret");
        assertThat(messages).hasSize(1);
        assertThat(backendBodies).isEmpty();
    }

    @Test
    void inactiveBindingAndLookupErrorsNeverImplyActiveOrUnlinked() throws Exception {
        lookupStatus = 200; accountStatus = "DISABLED";
        var handler = handler();
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages.getLast()).contains("Telegram привязан, но аккаунт пока не активен").doesNotContain("👤 Аккаунт");
        for (int status : List.of(401, 403, 429, 503)) {
            lookupStatus = status;
            handler.handle(json.readTree(update("/start", "private")));
            assertThat(edits.getLast()).contains("Не удалось загрузить аккаунт", "menu:v1:home")
                    .doesNotContain("Создайте аккаунт", "engineer", "503", "fake-service-secret", "web_app");
        }
        navigate(handler, "menu:v1:help", 1);
        assertThat(edits.getLast()).contains("❓ Чем помочь?", "menu:v1:help_login");
        navigate(handler, "menu:v1:launcher", 1);
        assertThat(edits.getLast()).contains("Windows (x64)", "https://example.com/launcher");
        navigate(handler, "menu:v1:launcher_windows", 1);
        assertThat(edits.getLast()).contains("https://example.com/launcher");
        lookupStatus = 200; accountBody = "{}";
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(edits.getLast()).contains("Не удалось загрузить аккаунт", "menu:v1:home");
    }

    @Test
    void staleAndUnknownCallbacksRecoverWithoutVerificationMutation() throws Exception {
        var handler = handler();
        handler.handle(json.readTree(update("/start", "private")));
        navigate(handler, "menu:v0:account", 1);
        assertThat(answers.getLast()).contains("устарела");
        navigate(handler, "menu:v1:help", 99);
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(1);
        assertThat(edits.getLast()).contains("Добро пожаловать");
        navigate(handler, "verify:invalid", 1);
        assertThat(backendBodies).isEmpty();
        assertThat(messages).hasSize(1);
    }

    @Test
    void deletedMenuIsReplacedOnceAndUnchangedEditDoesNotCreateMessages() throws Exception {
        var handler = handler();
        handler.handle(json.readTree(update("/start", "private")));
        editStatus = 400; editError = "Bad Request: message is not modified";
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages).hasSize(1);
        editError = "Bad Request: message to edit not found";
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages).hasSize(2);
        editStatus = 200;
        navigate(handler, "menu:v1:help", 2);
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(2);
        editStatus = 500;
        assertThatThrownBy(() -> handler.handle(json.readTree(update("/start", "private"))))
            .isInstanceOf(java.io.IOException.class).hasMessage("Telegram communication failed");
        assertThat(messages).hasSize(2);
    }

    @Test
    void confirmationAndRepeatedStartReuseCanonicalMenuAndRemoveProof() throws Exception {
        var handler = handler();
        handler.handle(json.readTree(update("/start", "private")));
        handler.handle(json.readTree(update("/code ABCDE-FGHJK", "private")));
        navigate(handler, "verify:" + token, 2);
        assertThat(edits.getLast()).contains("Аккаунт подтверждён", "Вернитесь в окно регистрации").doesNotContain(token, "verify:");
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(1);
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(1);
        assertThat(messages).hasSize(1);
    }

    @Test
    void unavailableRegistrationKeepsRetryProofAndDoesNotLeakSecrets() throws Exception {
        var handler = handler();
        prepareStatus = 503;
        handler.handle(json.readTree(update("/start " + token, "private")));
        assertThat(messages.getLast()).contains("сейчас недоступно").doesNotContain(token);
        acceptStatus = 503;
        navigate(handler, "verify:" + token, 3);
        assertThat(edits.getLast()).contains("Повторить подтверждение");
        assertThat(json.readTree(edits.getLast()).path("text").asText()).doesNotContain(token, "fake-service-secret");
        acceptStatus = 200;
        navigate(handler, "verify:" + token, 3);
        assertThat(edits.getLast()).contains("Аккаунт подтверждён", "Вернитесь в окно регистрации")
                .doesNotContain(token, "verify:", "Повторить подтверждение");
    }

    @Test
    void launcherDownloadHasNoPlaceholderDefaultAndRejectsUnsafeUrls() throws Exception {
        assertThat(BotMain.launcherUrl(Map.of())).isNull();
        assertThat(BotMain.launcherUrl(Map.of("LAUNCHER_DOWNLOAD_URL", "https://downloads.example.org/setup.exe")))
            .isEqualTo("https://downloads.example.org/setup.exe");
        for (String url : List.of("http://example.com", "https://user:secret@example.com/x", "https:///missing", "https://example.com/#fragment")) {
            assertThatThrownBy(() -> BotMain.launcherUrl(Map.of("LAUNCHER_DOWNLOAD_URL", url)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("secret");
        }
        var handler = new BotHandler("create_test_bot", null, backendClient(), telegramClient());
        handler.handle(json.readTree(update("/start", "private")));
        navigate(handler, "menu:v1:launcher", 1);
        navigate(handler, "menu:v1:launcher_windows", 1);
        assertThat(edits.getLast()).contains("Ссылка пока не настроена для Windows", "menu:v1:launcher")
                .doesNotContain("\"url\"", "https://");
    }

    @Test
    void connectionFailureHasSafeReplyAndNavigationRecoversAfterProcessRestart() throws Exception {
        var handler = handler();
        backend.stop(0);
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages.getLast()).contains("Не удалось загрузить аккаунт", "menu:v1:home")
                .doesNotContain("127.0.0.1", "fake-service-secret");
        // New process has no menu cache but can adopt the message supplied by a trusted callback update.
        navigate(handler(), "menu:v1:help", 1);
        assertThat(edits.getLast()).contains("❓ Чем помочь?", "menu:v1:help_login");
        assertThat(messages).hasSize(1);
    }

    @Test
    void freshAccountLookupPreventsStaleActiveMenuAfterDisableAndCrossUserNavigation() throws Exception {
        lookupStatus = 200;
        var handler = new BotHandler("create_test_bot", null, null, backendClient(), telegramClient(),
                Set.of(), "https://example.com/mini/");
        handler.handle(json.readTree(update("/start", "private")));
        assertThat(messages.getFirst()).contains("🏙 Города", "engineer");
        accountStatus = "DISABLED";
        navigate(handler, "menu:v1:account", 1);
        // Changing the persistent keyboard requires a new Telegram message.
        assertThat(messages).hasSize(2);
        assertThat(messages.getLast()).contains("аккаунт пока не активен", "🆘 Поддержка")
                .doesNotContain("engineer", "🏙 Города", "web_app", "У меня есть код");
        assertThat(retired).hasSize(1);
        assertThat(json.readTree(retired.getFirst()).path("message_id").asLong()).isEqualTo(1);
        int count = edits.size();
        handler.handle(json.readTree("{\"callback_query\":{\"id\":\"cross-user\",\"data\":\"menu:v1:account\",\"from\":{\"id\":999,\"is_bot\":false},\"message\":{\"message_id\":1,\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}"));
        assertThat(edits).hasSize(count);
        assertThat(messages).hasSize(2);
        assertThat(backendBodies).isEmpty();
    }

    private void incoming(BotHandler handler, String text, long id) throws Exception {
        var update = json.readTree(update(text, "private"));
        ((tools.jackson.databind.node.ObjectNode)update.path("message")).put("message_id", id);
        handler.handle(update);
    }
    @Test void realIncomingMessagesMoveMenuDownWhileCallbacksReuseNewAnchor() throws Exception {
        var handler = handler();
        incoming(handler, "/start", 100);
        incoming(handler, "hello", 102);
        assertThat(messages).hasSize(2);
        assertThat(retired).hasSize(1);
        var cleanup = json.readTree(retired.getFirst());
        assertThat(cleanup.path("message_id").asLong()).isEqualTo(1);
        assertThat(cleanup.path("reply_markup").path("inline_keyboard").isEmpty()).isTrue();
        navigate(handler, "menu:v1:help", 2);
        navigate(handler, "menu:v1:home", 2);
        assertThat(messages).hasSize(2);
        assertThat(edits).hasSize(2).allMatch(e -> json.readTree(e).path("message_id").asLong() == 2);
        assertThat(backendBodies).isEmpty();
    }
    @Test void moveButtonAndMenuCommandBringMenuToBottomWithoutMutations() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        navigate(handler, "menu:v1:here", 1);
        assertThat(messages).hasSize(2);
        incoming(handler, "/menu", 104);
        assertThat(messages).hasSize(3);
        assertThat(messages.getLast()).contains("Добро пожаловать", "Скачать лаунчер", "У меня есть код")
                .doesNotContain("Не понял сообщение");
        assertThat(retired).hasSize(2);
        assertThat(json.readTree(retired.getLast()).path("message_id").asLong()).isEqualTo(2);
        assertThat(backendBodies).isEmpty();
    }
    @Test void retirementFailureDoesNotBreakNewMenuOrCauseDuplicateMessages() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        cleanupStatus = 400;
        incoming(handler, "/start", 102);
        navigate(handler, "menu:v1:help", 2);
        assertThat(messages).hasSize(2);
        assertThat(edits.getLast()).contains("Чем помочь?", "menu:v1:help_login");
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(2);
    }
    @Test void phoneProofMovesDownAndStillRequiresExplicitConfirmation() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        incoming(handler, "/code ABCDE-FGHJK", 102);
        assertThat(messages.getLast()).contains("Подтвердить регистрацию");
        assertThat(backendBodies).hasSize(1);
        navigate(handler, "verify:" + token, 2);
        assertThat(backendBodies).hasSize(2);
        assertThat(edits.getLast()).contains("Аккаунт подтверждён", "Вернитесь в окно регистрации").doesNotContain(token, "verify:");
        assertThat(messages).hasSize(2);
    }
    @Test void deviceProofMovesDownWithoutAutomaticApproval() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        incoming(handler, "/start d_" + token, 102);
        assertThat(messages.getLast()).contains("Подтвердить устройство");
        assertThat(backendBodies).hasSize(1);
        navigate(handler, "trust:" + deviceId, 2);
        assertThat(backendBodies.getLast()).contains("/approve");
        assertThat(edits.getLast()).contains("Устройство подтверждено");
    }
    @Test void oldNavigationCannotRestoreRetiredAccountPage() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        incoming(handler, "/menu", 102);
        navigate(handler, "menu:v1:account", 1);
        assertThat(edits.getLast()).contains("Добро пожаловать").doesNotContain("Имя:");
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(2);
    }
    @Test void unsuccessfulMoveKeepsOldButtonsUntilNewMessageIsAccepted() throws Exception {
        var handler = handler(); incoming(handler, "/start", 100);
        sendStatus = 500;
        assertThatThrownBy(() -> incoming(handler, "/menu", 102)).isInstanceOf(java.io.IOException.class);
        assertThat(retired).isEmpty();
        sendStatus = 200;
        navigate(handler, "menu:v1:home", 1);
        assertThat(retired).hasSize(1);
        navigate(handler, "menu:v1:help", 3);
        assertThat(json.readTree(edits.getLast()).path("message_id").asLong()).isEqualTo(3);
    }
    @Test void platformDownloadsAndSituationalHelpRemainAvailableDuringBackendOutage() throws Exception {
        var handler = new BotHandler("create_test_bot", "https://example.com/windows", "https://example.com/mac", backendClient(), telegramClient(), Set.of());
        handler.handle(json.readTree(update("/start", "private")));
        backend.stop(0);
        navigate(handler, "menu:v1:launcher", 1);
        assertThat(edits.getLast()).contains("Windows (x64)", "macOS (Apple Silicon)", "https://example.com/windows", "https://example.com/mac")
            .doesNotContain("menu:v1:launcher_windows", "menu:v1:launcher_macos");
        navigate(handler, "menu:v1:launcher_macos", 1);
        assertThat(edits.getLast()).contains("https://example.com/mac", "macOS").doesNotContain("https://example.com/windows");
        navigate(handler, "menu:v1:launcher_windows", 1);
        assertThat(edits.getLast()).contains("https://example.com/windows").doesNotContain("https://example.com/mac");
        for (String topic : List.of("start", "code", "login", "game", "access")) {
            navigate(handler, "menu:v1:help_" + topic, 1);
            assertThat(edits.getLast()).contains("← Помощь", "support:new:" + topic, "menu:v1:help").doesNotContain("Сервис аккаунтов");
        }
        assertThat(backendBodies).isEmpty();
    }
    @Test void missingMacDownloadNeverFallsBackToWindowsAndConfigUsesExplicitOverride() throws Exception {
        var handler=handler(); handler.handle(json.readTree(update("/start", "private")));
        navigate(handler,"menu:v1:launcher_macos",1);
        assertThat(edits.getLast()).contains("не настроена для macOS").doesNotContain("\"url\"", "https://example.com/launcher");
        assertThat(BotMain.launcherUrl(Map.of("LAUNCHER_DOWNLOAD_URL","https://example.com/old","LAUNCHER_WINDOWS_DOWNLOAD_URL","https://example.com/new"))).isEqualTo("https://example.com/new");
        assertThat(BotMain.launcherUrl(Map.of("LAUNCHER_DOWNLOAD_URL","https://example.com/old","LAUNCHER_WINDOWS_DOWNLOAD_URL",""))).isNull();
        assertThat(BotMain.downloadUrl(Map.of(),"LAUNCHER_MACOS_DOWNLOAD_URL")).isNull();
        for(String url:List.of("http://example.com", "https://secret:password@example.com/mac", "https://example.com/mac#fragment"))
            assertThatThrownBy(()->BotMain.downloadUrl(Map.of("LAUNCHER_MACOS_DOWNLOAD_URL",url),"LAUNCHER_MACOS_DOWNLOAD_URL")).isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("password");
    }
    @Test void navigationAndCommandsCancelCommunityReplyBeforeNextText() throws Exception {
        var handler=handler(); handler.handle(json.readTree(update("/start","private")));
        for(String exit:List.of("/start", "/menu", "/help", "/cancel", "/cancel@create_test_bot", "callback")) {
            navigate(handler,"community:reply:"+deviceId,1);
            if(exit.equals("callback")) navigate(handler,"menu:v1:help",1);
            else handler.handle(json.readTree(update(exit,"private")));
            handler.handle(json.readTree(update("ordinary text","private")));
            String page=edits.isEmpty()?messages.getLast():edits.getLast();
            assertThat(page).contains("Не понял сообщение");
        }
        assertThat(backendBodies).isEmpty();
    }
    @Test void registrationCodeExitsReplyModeAndConfirmationHasNoMoveButton() throws Exception {
        var handler=handler(); handler.handle(json.readTree(update("/start","private")));
        navigate(handler,"community:reply:"+deviceId,1);
        handler.handle(json.readTree(update("ABCDE-FGHJK","private")));
        assertThat(backendBodies).hasSize(1);
        assertThat(edits.getLast()).contains("Подтвердить регистрацию").doesNotContain("menu:v1:here");
        navigate(handler,"verify:"+token,1);
        assertThat(backendBodies).hasSize(2);
        assertThat(edits.getLast()).contains("Аккаунт подтверждён").doesNotContain(token);
    }
    @Test void communityReplyCancelsBroadcastComposerAndCancelIsExplicit() throws Exception {
        var handler=new BotHandler("create_test_bot",null,backendClient(),telegramClient(),Set.of(123456789012L));
        navigate(handler,"broadcast:new",1);
        navigate(handler,"community:reply:"+deviceId,1);
        handler.handle(json.readTree(update("/cancel","private")));
        assertThat(messages.getLast()).contains("Ввод отменён", "Скачать лаунчер", "Администрирование");
        handler.handle(json.readTree(update("ordinary text","private")));
        assertThat(edits.getLast()).contains("Не понял сообщение");
        assertThat(backendBodies).isEmpty();
    }
    @Test void codeAndWhitespaceCommandCannotBecomeBroadcastDrafts() throws Exception {
        var handler=new BotHandler("create_test_bot",null,backendClient(),telegramClient(),Set.of(123456789012L));
        navigate(handler,"broadcast:new",1);
        handler.handle(json.readTree(update("ABCDE-FGHJK","private")));
        assertThat(backendBodies).hasSize(1);
        assertThat(json.readTree(backendBodies.getFirst()).path("verificationCode").asText()).isEqualTo("ABCDE-FGHJK");
        navigate(handler,"broadcast:new",1);
        handler.handle(json.readTree(update("  /cancel  ","private")));
        assertThat(messages.getLast()).contains("Ввод отменён", "Скачать лаунчер", "Администрирование");
        assertThat(backendBodies).hasSize(1);
    }
    @Test void replyStillSubmitsOnceAndInvalidTextKeepsInputMode() throws Exception {
        backend.createContext("/api/internal/community/action", exchange -> {
            backendBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body="{\"status\":\"QUEUED\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        var handler=handler();
        navigate(handler,"community:reply:"+deviceId,1);
        handler.handle(json.readTree(update("x".repeat(501),"private")));
        assertThat(backendBodies).isEmpty();
        handler.handle(json.readTree(update("Hello neighbour","private")));
        assertThat(backendBodies).hasSize(1);
        assertThat(json.readTree(backendBodies.getFirst()).path("action").asText()).isEqualTo("REPLY");
        assertThat(json.readTree(backendBodies.getFirst()).path("text").asText()).isEqualTo("Hello neighbour");
        handler.handle(json.readTree(update("second text","private")));
        assertThat(backendBodies).hasSize(1);
    }
    @Test void preferencesUseDesiredStateAndRejectStaleOrCrossUserButtons() throws Exception {
        lookupStatus=200;var handler=handler();handler.handle(json.readTree(update("/start","private")));
        navigate(handler,"menu:v1:pref:news:off",1);
        navigate(handler,"menu:v1:pref:news:off",1);
        assertThat(backendBodies).hasSize(2).allMatch(body->body.contains("\"enabled\":false"));
        assertThat(edits.getLast()).contains("Новости · выкл.", "menu:v1:pref:news:on").containsOnlyOnce("support:availability")
            .doesNotContain("menu:v1:pref:news:off");
        navigate(handler,"menu:v1:pref:news:on",99);
        assertThat(backendBodies).hasSize(2);
        handler.handle(json.readTree("{\"callback_query\":{\"id\":\"cross\",\"data\":\"menu:v1:pref:news:on\",\"from\":{\"id\":999},\"message\":{\"message_id\":1,\"chat\":{\"id\":123456789012,\"type\":\"private\"}}}}"));
        assertThat(backendBodies).hasSize(2);
        accountStatus="DISABLED";navigate(handler,"menu:v1:pref:news:on",1);
        assertThat(backendBodies).hasSize(2);
        assertThat(messages.getLast()).contains("аккаунт пока не активен", "🆘 Поддержка").doesNotContain("menu:v1:pref:", "web_app", "У меня есть код");
    }
    @Test void failedPreferenceWriteNeverClaimsSuccessOrBlindlyRepeatsMutation() throws Exception {
        lookupStatus=200;var handler=handler();handler.handle(json.readTree(update("/start","private")));
        companionStatus=503;navigate(handler,"menu:v1:pref:news:off",1);
        assertThat(edits.getLast()).contains("Изменение могло примениться","menu:v1:preferences").doesNotContain("menu:v1:pref:news:off");
        assertThat(backendBodies).hasSize(1);
        companionStatus=200;navigate(handler,"menu:v1:preferences",1);
        assertThat(edits.getLast()).contains("Новости · выкл.", "menu:v1:pref:news:on").doesNotContain("menu:v1:pref:news:off");
        assertThat(backendBodies).hasSize(1);
    }
    @Test void v21StartDownloadAndProfileNavigation() throws Exception {
        var h=new BotHandler("create_test_bot","https://example.com/win","https://example.com/mac",backendClient(),telegramClient(),Set.of());
        incoming(h,"/start",20);
        assertThat(messages.getLast()).contains("Скачать лаунчер","У меня есть код","Помощь");
        incoming(h,"📥 Скачать игру",21);
        assertThat(messages.getLast()).contains("https://example.com/win","Windows (x64)","https://example.com/mac","Apple Silicon");
        lookupStatus=200;
        incoming(h,"/menu",22);
        var rows=json.readTree(messages.getLast()).path("reply_markup").path("keyboard");
        assertThat(rows.size()).isEqualTo(3);
        assertThat(rows.toString()).contains("Сервер","Мой профиль","Помощь","Скачать лаунчер","Города","Уведомления");
        incoming(h,"👤 Мой профиль",23);
        assertThat(messages.getLast()).contains("Устройства","Мои города","Уведомления");
    }

    @Test void v21GuestComposeBackCancelStaleAndSubmit() throws Exception {
        var writes=new ArrayList<String>();
        backend.createContext("/api/internal/support/",ex -> {
            String body=new String(ex.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            if(!body.isEmpty()) writes.add(body);
            byte[] data=(body.isEmpty()?"[]":"{\"ticket\":{\"id\":\""+deviceId+"\",\"username\":\"Guest\",\"status\":\"OPEN\"},\"messages\":[{\"text\":\"problem\",\"authorRole\":\"PLAYER\",\"createdAt\":\"2026-01-01T00:00:00Z\"}]}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200,data.length);ex.getResponseBody().write(data);ex.close();
        });
        var h=handler();
        incoming(h,"/start",20);
        navigate(h,"menu:v1:help_login",1);
        assertThat(edits.getLast()).contains("support:new:login");
        navigate(h,"support:new:login",1);
        navigate(h,"support:new:login",1);
        assertThat(edits.getLast()).contains("Опишите проблему");
        navigate(h,"support:home",1);
        incoming(h,"После возврата",21);
        navigate(h,"support:new:login",1);
        assertThat(edits.getLast()).doesNotContain("Опишите проблему");
        navigate(h,"support:new:login",2);
        incoming(h,"/cancel",22);
        assertThat(messages.getLast()).contains("Ввод отменён");
        navigate(h,"support:new:login",3);
        incoming(h,"Проблема со входом",23);
        assertThat(writes).hasSize(1);
        assertThat(writes.getFirst()).contains("Проблема со входом","login").doesNotContain("verificationToken","password");
        assertThat(messages.getLast()).contains("Получено","12345678");
    }
}
