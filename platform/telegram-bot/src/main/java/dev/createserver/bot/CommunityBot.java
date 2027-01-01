package dev.createserver.bot;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import tools.jackson.databind.JsonNode;
/** Private-chat interactions; Backend binds each notice to the verified Telegram owner. */
final class CommunityBot {
    private CommunityBot(){}
    private record Pending(UUID notice,long expires){}
    private static final Map<Long,Pending> replies=new LinkedHashMap<>(){protected boolean removeEldestEntry(Map.Entry<Long,Pending> e){return size()>1000;}};
    static void leave(long actor) {
        replies.remove(actor);
    }

    static boolean handle(JsonNode update,long actor,BackendClient backend,TelegramClient telegram)throws IOException,InterruptedException {
        boolean callback=update.has("callback_query");var event=callback?update.path("callback_query"):update.path("message");String data=event.path("data").asText();
        if(callback&&data.startsWith("community:")){
            telegram.answer(event.path("id").asText());String[] parts=data.split(":");if(parts.length!=3)return true;UUID notice;try{notice=UUID.fromString(parts[2]);}catch(IllegalArgumentException invalid){return true;}
            String action=parts[1];
            if(action.equals("reply")){
                telegram.send(actor,"✉️ Ответ игроку\n\nНапишите сообщение до 500 символов в течение 5 минут.\n/cancel — отменить ответ. Переход в меню также отменит ввод.",null);
                replies.put(actor,new Pending(notice,System.currentTimeMillis()+300000));
                return true;
            }
            if(!Set.of("accept","decline","mute").contains(action))return true;
            submit(update,actor,notice,action.toUpperCase(Locale.ROOT),"",backend,telegram);return true;
        }
        if(!callback&&replies.containsKey(actor)){
            var pending=replies.get(actor);String text=event.path("text").asText();if(pending.expires()<System.currentTimeMillis()){leave(actor);return false;}
            if (text.isBlank() || text.length() > 500 || text.chars().anyMatch(c -> Character.isISOControl(c) || c == '§')) {
                telegram.send(actor, "Напишите ответ в одну строку, до 500 символов, без знака §. Для отмены нажмите /cancel.", null);
                return true;
            }
            leave(actor);
            submit(update,actor,pending.notice(),"REPLY",text,backend,telegram);
            return true;
        }return false;
    }
    private static void submit(JsonNode update,long actor,UUID notice,String action,String text,BackendClient backend,TelegramClient telegram)throws InterruptedException,IOException {
        UUID request=UUID.nameUUIDFromBytes(("community:"+actor+":"+update.path("update_id").asLong()+":"+notice).getBytes(StandardCharsets.UTF_8));
        String reply;
        try {
            var result = backend.deviceRequest("/api/internal/community/action",
                Map.of("telegramUserId", actor, "notice", notice, "action", action, "text", text, "request", request));
            reply = switch (result.path("status").asText()) {
                case "QUEUED" -> "Запрос в очереди. Результат придёт отдельным сообщением.";
                case "ok", "duplicate" -> "Игровой сервер уже подтвердил действие.";
                default -> "Не удалось выполнить действие. Проверьте раздел «Сообщество» в игре.";
            };
        } catch (IOException unavailable) {
            reply = "Не удалось подтвердить действие. Перед повтором проверьте раздел «Сообщество» в игре.";
        }
        telegram.send(actor, reply, null);
    }
    static void deliver(BackendClient backend,TelegramClient telegram)throws InterruptedException {
        try {
            for (int attempted = 0; attempted < 3;) {
                var rows = backend.deviceRequest("/api/internal/community/claim", Map.of());
                if (!rows.isArray() || rows.size() > 3) throw new IOException("Invalid notice batch");
                if (rows.isEmpty()) return;
                attempted += rows.size();
                for (var n : rows) {
                    UUID id=UUID.fromString(n.path("id").asText()),token=UUID.fromString(n.path("attemptToken").asText());long actor=n.path("telegramUserId").asLong();String kind=n.path("kind").asText(),peer=n.path("peer").asText(),body=n.path("text").asText();if(actor<=0||body.length()>500||peer.length()>64)throw new IOException();
                    var buttons=new ArrayList<List<Map<String,String>>>();String title;
                    if(kind.equals("MESSAGE")){title="RE:CREATED · Сообщение от "+peer;buttons.add(List.of(Map.of("text","Ответить","callback_data","community:reply:"+id),Map.of("text","Отключить диалог","callback_data","community:mute:"+id)));}
                    else if(kind.equals("INVITE")){title="RE:CREATED · Приглашение в город от "+peer;if(n.path("invitation").asBoolean())buttons.add(List.of(Map.of("text","Принять","callback_data","community:accept:"+id),Map.of("text","Отклонить","callback_data","community:decline:"+id)));}
                    else if (kind.startsWith("CR_")) {
                        title = "RE:CREATED · Финансы";
                        body = financeText(kind, peer, body);
                    } else title="RE:CREATED · Результат действия";
                    String outcome;
                    try {
                        String detail = body.isBlank() ? "Подробности доступны в «Сообществе» в игре." : body;
                        telegram.sendPage(actor, new BotPage(title + "\n" + detail, buttons));
                        outcome = "SENT";
                    } catch (TelegramClient.Rejected rejected) {
                        outcome = rejected.status() >= 500 ? "UNCERTAIN" : "FAILED";
                    } catch (IOException uncertain) {
                        outcome = "UNCERTAIN";
                    }
                    backend.deviceRequest("/api/internal/community/ack",Map.of("id",id,"attemptToken",token,"outcome",outcome));
                }
            }
        }catch(IOException|IllegalArgumentException unavailable){System.err.println("Community notifications deferred.");}
    }

    static String financeText(String kind, String peer, String amount) {
        String title = switch (kind) {
            case "CR_IN" -> "Получен перевод";
            case "CR_OUT" -> "Перевод отправлен";
            case "CR_DUE" -> "Вам пришёл запрос на оплату";
            case "CR_REQUEST" -> "Запрос на оплату отправлен";
            case "CR_PAID" -> "Вы оплатили запрос";
            case "CR_RECEIVED" -> "Ваш запрос оплачен";
            case "CR_DECLINED" -> "Ваш запрос отклонён";
            case "CR_REFUSED" -> "Вы отклонили запрос";
            case "CR_CANCELLED" -> "Запрос отозван отправителем";
            case "CR_RECALLED" -> "Вы отозвали запрос";
            case "CR_EXPIRED" -> "Срок запроса истёк";
            case "CR_DEPOSIT" -> "Вы пополнили казну города";
            case "CR_WITHDRAW" -> "Вы получили деньги из казны";
            default -> throw new IllegalArgumentException("Invalid finance kind");
        };
        if (amount.isBlank()) return title + "\nПодробности в разделе «Финансы» в игре.";
        String sign = switch (kind) {
            case "CR_IN", "CR_RECEIVED", "CR_WITHDRAW" -> "+";
            case "CR_OUT", "CR_PAID", "CR_DEPOSIT" -> "−";
            default -> "";
        };
        String cr = String.format(Locale.US, "%,d", Long.parseLong(amount)).replace(',', ' ');
        return title + "\n" + sign + cr + " CR" + (peer.isBlank() ? "" : " · " + peer);
    }
}
