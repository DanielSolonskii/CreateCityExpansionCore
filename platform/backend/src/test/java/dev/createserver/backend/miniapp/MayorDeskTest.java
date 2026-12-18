package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import static dev.createserver.backend.miniapp.MayorService.JSON;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "MINI_APP_BOT_TOKEN=test-only-miniapp-key","GAME_SERVER_ID=mini-test",
        "CCEC_BACKEND_SECRET=game-test-only-independent-secret-at-least-32",
        "BOT_BACKEND_SECRET=telegram-test-only-independent-secret-at-least-32",
        "spring.datasource.url=jdbc:h2:mem:mayor;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
class MayorDeskTest extends MiniAppContract {
    @Autowired CompanionService companion;
    @Autowired MayorService service;
    @Autowired MayorExchange exchange;
    @Autowired MayorNotifications notices;
    final UUID city=UUID.randomUUID(),peer=UUID.randomUUID(),project=UUID.randomUUID();
    final String path="/api/mini-app/mayor/"+city;
    final String game="/api/internal/game/mayor";
    final String bot="/api/internal/telegram/mayor/";
    final long applicant=telegram+1000;
    long observed;

    @BeforeEach void setUpCity() {
        db.update("INSERT INTO minecraft_identity(minecraft_uuid,platform_user_id,current_name) VALUES(?,?,'Tori')",peer,other);
        db.update("INSERT INTO telegram_identity(telegram_user_id,platform_user_id,verified_at) VALUES(?,?,CURRENT_TIMESTAMP)",
                applicant,other);
        snapshot("OWNER");
    }

    private void snapshot(String role) {
        var cityState=new CompanionService.City(city,"Ладога",3,5,1200,List.of(new CompanionService.Member(mc,role)));
        observed=Math.max(System.currentTimeMillis(),observed+2);
        companion.receive(new CompanionService.Snapshot("mini-test",boot,Instant.ofEpochMilli(observed),List.of(cityState),List.of()));
    }

    @AfterEach void clearTown() {
        for(String table:List.of("mayor_action","mayor_application","mayor_notice","mayor_desk"))
            db.update("DELETE FROM "+table+" WHERE city=?",city);
        db.update("DELETE FROM companion_snapshot WHERE server_id='mini-test'");
        db.update("DELETE FROM minecraft_identity WHERE platform_user_id=?",other);
        db.update("DELETE FROM telegram_identity WHERE platform_user_id=?",other);
    }

    private HttpResponse<String> post(String path,Object body,String header,String value) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Content-Type","application/json").header(header,value)
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode view(boolean issue) {
        return JSON.valueToTree(Map.of("cityId",city,"name","Ладога","members",List.of(Map.of("id",mc,"role","OWNER")),
                "logistics",Map.of("routes",List.of(Map.of("name","Южный","problem",issue))),
                "projects",List.of(Map.of("id",project,"title","Вокзал","revision",5,"canAssign",issue,"canReturn",false,
                        "applicants",issue?List.of(Map.of("id",peer,"name","Tori")):List.of())),
                "treasury",Map.of("balance",issue?0:100)));
    }

    private MayorExchange.Batch batch(MayorExchange.Snapshot snapshot,MayorExchange.Ack... receipts) {
        return new MayorExchange.Batch("mini-test",snapshot,List.of(receipts));
    }

    private MayorExchange.Snapshot capture(boolean issue) {
        observed=Math.max(System.currentTimeMillis(),observed+2);
        return new MayorExchange.Snapshot(city,mc,observed,view(issue));
    }

    private void openDesk() {
        assertThat(service.desk(telegram,city).current()).isFalse();
        assertThat(exchange.exchange(batch(null)).watch()).isEqualTo(new MayorExchange.Watch(city,mc));
        exchange.exchange(batch(capture(false)));
        assertThat(service.desk(telegram,city).current()).isTrue();
    }

    @Test void provisionedGameNamesAreSharedByProfileServerAndMemberList() throws Exception {
        db.update("UPDATE minecraft_identity SET current_name='CopperCat',join_name='cs1234567890abcd' WHERE minecraft_uuid=?",mc);
        var account=companion.account(telegram);
        assertThat(account.username()).isEqualTo("CopperCat");
        assertThat(account.cities().getFirst().members()).containsExactly("CopperCat");
        var dashboard=JSON.readTree(request("/api/mini-app/dashboard",proof(telegram)).body());
        assertThat(dashboard.path("profile").path("username").asText()).isEqualTo("CopperCat");
        assertThat(dashboard.path("server").path("players").get(0).asText()).isEqualTo("CopperCat");
        assertThat(CompanionNames.roster(db,List.of(UUID.randomUUID(),mc))).containsExactly("Игрок","CopperCat");
        assertThat(CompanionNames.display("cs1234567890abcd","cs1234567890abcd","older")).isEqualTo("older");
    }

    @Test void signedHttpFlowRequiresDistinctIdentitiesAndServerConfirmation() throws Exception {
        assertThat(request(path,null).statusCode()).isEqualTo(401);
        assertThat(request(path,proof(applicant)).statusCode()).isEqualTo(403);
        assertThat(request(path,proof(telegram)).statusCode()).isEqualTo(200);
        assertThat(post(game,batch(null),"Authorization","tma "+proof(telegram)).statusCode()).isEqualTo(401);
        assertThat(post(bot+"claim",Map.of(),"X-Game-Service-Secret","game-test-only-independent-secret-at-least-32").statusCode()).isEqualTo(401);
        var first=post(game,batch(capture(false)),"X-Game-Service-Secret","game-test-only-independent-secret-at-least-32");
        assertThat(first.statusCode()).as(first.body()).isEqualTo(200);
        var id=UUID.randomUUID();
        var action=new MayorActions.Request(id,"ANNOUNCE",Map.of("text","Общее собрание в 19:00"));
        for(int i=0;i<2;i++) {
            var response=post(path+"/actions",action,"Authorization","tma "+proof(telegram));
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            assertThat(response.body()).contains("PENDING");
        }
        assertThat(service.announcements(telegram,city)).isEmpty();
        var jobs=exchange.exchange(batch(null)).commands();
        assertThat(jobs).hasSize(1);
        assertThat(jobs.getFirst().actor()).isEqualTo(mc);
        assertThat(jobs.getFirst().city()).isEqualTo(city);
        assertThat(jobs.getFirst().id()).isEqualTo(id);
        var receipt=new MayorExchange.Ack(id,"ok");
        assertThat(exchange.exchange(batch(capture(false),receipt)).commands()).isEmpty();
        exchange.exchange(batch(null,receipt));
        assertThat(JSON.readTree(request(path+"/actions/"+id,proof(telegram)).body()).path("status").asText()).isEqualTo("OK");
        assertThat(service.announcements(telegram,city)).singleElement().satisfies(a->assertThat(a.text()).contains("собрание"));
        assertThat(request(path+"/announcements",proof(applicant)).statusCode()).isEqualTo(403);
        assertThat(service.action(telegram,city,action).status()).isEqualTo("OK");
    }

    @Test void applicationCreatesOneInvitationAndRemainsPendingUntilGameAccepts() {
        openDesk();
        assertThat(service.cities(applicant)).singleElement().matches(c->!c.applied());
        service.preferences(telegram,city,new MayorNotifications.Preferences(true,false,false,false,false,false));
        service.apply(applicant,city,"Готов строить");
        service.apply(applicant,city,"Повтор");
        assertThat(service.cities(applicant)).singleElement().matches(MayorService.Listing::applied);
        var rows=service.desk(telegram,city).applications();
        assertThat(rows).hasSize(1);
        var app=rows.getFirst();
        assertThat(app.name()).isEqualTo("Tori");
        var notifications=notices.claim();
        assertThat(notifications).singleElement().satisfies(n->{
            assertThat(n.item()).isEqualTo(app.id());
            assertThat(n.telegramUserId()).isEqualTo(telegram);
        });
        var request=new MayorActions.Request(UUID.randomUUID(),"APPROVE_APPLICATION",Map.of("application",app.id().toString()));
        service.action(telegram,city,request);
        assertThatThrownBy(()->service.action(telegram,city,new MayorActions.Request(UUID.randomUUID(),
                "DECLINE_APPLICATION",request.args()))).isInstanceOf(AccountFailure.class);
        var job=exchange.exchange(batch(null)).commands().getFirst();
        assertThat(job.kind()).isEqualTo("INVITE");
        assertThat(job.args().path("target").asText()).isEqualTo(peer.toString());
        assertThat(job.args().size()).isOne();
        exchange.exchange(batch(null,new MayorExchange.Ack(job.id(),"full")));
        assertThat(service.desk(telegram,city).applications()).hasSize(1);
        var retry=new MayorActions.Request(UUID.randomUUID(),"APPROVE_APPLICATION",request.args());
        service.action(telegram,city,retry);
        exchange.exchange(batch(null));
        exchange.exchange(batch(null,new MayorExchange.Ack(retry.request(),"ok")));
        assertThat(service.desk(telegram,city).applications()).isEmpty();
        assertThat(service.desk(telegram,city).history()).hasSize(2);
    }

    @Test void subscriptionsAreOptInBoundToOwnerAndDoNotReplay() {
        openDesk();
        exchange.exchange(batch(capture(true)));
        assertThat(notices.claim()).isEmpty();
        service.preferences(telegram,city,new MayorNotifications.Preferences(true,true,true,true,true,true));
        exchange.exchange(batch(capture(false)));
        exchange.exchange(batch(capture(true)));
        assertThat(notices.claim()).isEmpty(); // online + offlineOnly
        db.update("UPDATE server_bridge_boot SET players='' WHERE boot_id=?",boot);
        exchange.exchange(batch(capture(false)));
        exchange.exchange(batch(capture(true)));
        exchange.exchange(batch(capture(true)));
        var deliveries=notices.claim();
        assertThat(deliveries).extracting(MayorNotifications.Delivery::section)
                .containsExactlyInAnyOrder("projects","treasury","logistics");
        assertThat(notices.claim()).isEmpty();
        var n=deliveries.getFirst();
        assertThatThrownBy(()->notices.acknowledge(new MayorNotifications.Receipt(n.id(),UUID.randomUUID(),"SENT")))
                .isInstanceOf(AccountFailure.class);
        var ack=new MayorNotifications.Receipt(n.id(),n.attemptToken(),"UNCERTAIN");
        notices.acknowledge(ack);
        notices.acknowledge(ack);
        exchange.exchange(batch(capture(false)));
        exchange.exchange(batch(capture(true)));
        snapshot("RESIDENT");
        assertThat(notices.claim()).isEmpty();
        assertThatThrownBy(()->service.desk(telegram,city)).isInstanceOf(AccountFailure.class);
    }

    @Test void rejectsStaleViewsUntrustedFieldsAndUnrelatedActions() {
        openDesk();
        var latest=capture(true);
        exchange.exchange(batch(latest));
        exchange.exchange(batch(new MayorExchange.Snapshot(city,mc,latest.at()-1,view(false))));
        var args=Map.<String,Object>of("target",peer.toString(),"project",project.toString(),"revision",5);
        var request=new MayorActions.Request(UUID.randomUUID(),"ASSIGN",args);
        for(var invalid:List.of(new MayorActions.Request(UUID.randomUUID(),"ASSIGN",
                        Map.of("target",peer.toString(),"project",project.toString(),"revision",4)),
                new MayorActions.Request(UUID.randomUUID(),"ROLE",Map.of("target",peer.toString(),"role","OWNER","previousRole","ADMIN")),
                new MayorActions.Request(UUID.randomUUID(),"ANNOUNCE",Map.of("text","§4Подмена")),
                new MayorActions.Request(UUID.randomUUID(),"INVITE",Map.of("name","Tori","target",mc.toString())),
                new MayorActions.Request(UUID.randomUUID(),"WITHDRAW",Map.of("amount",45))))
            assertThatThrownBy(()->service.action(telegram,city,invalid)).isInstanceOf(AccountFailure.class);
        assertThatThrownBy(()->service.action(applicant,city,request)).isInstanceOf(AccountFailure.class);
        assertThat(service.action(telegram,city,request).status()).isEqualTo("PENDING");
        db.update("UPDATE mayor_action SET created_at=created_at-60000 WHERE id=?",request.request());
        assertThat(exchange.exchange(batch(null)).commands()).isEmpty();
        assertThat(service.result(telegram,city,request.request()).status()).isEqualTo("stale");
        db.update("UPDATE server_bridge_boot SET online=FALSE WHERE boot_id=?",boot);
        assertThat(service.desk(telegram,city).current()).isFalse();
        assertThatThrownBy(()->service.action(telegram,city,new MayorActions.Request(UUID.randomUUID(),"ASSIGN",args)))
                .isInstanceOf(AccountFailure.class);
    }

    @Test void losingOfficeNeverExposesNewApplicationsOrTheNewOwnersHistory() {
        openDesk();
        service.apply(applicant,city,"Готов строить");
        exchange.exchange(batch(new MayorExchange.Snapshot(city,mc,++observed,null)));
        var view=service.desk(telegram,city);
        assertThat(view.current()).isFalse();
        assertThat(view.desk()).isNull();
        assertThat(view.applications()).isEmpty();
        assertThat(view.history()).isEmpty();
        assertThatThrownBy(()->service.preferences(telegram,city,new MayorNotifications.Preferences(true,true,true,true,true,false)))
                .isInstanceOf(AccountFailure.class);
        snapshot("ENGINEER");
        assertThat(service.office(telegram,city).desk()).isNull();
        var data=JSON.valueToTree(Map.of("cityId",city,"officeRole","ENGINEER","projects",List.of(),
                "treasury",Map.of("balance",500),"members",List.of(),"invites",List.of()));
        exchange.exchange(batch(new MayorExchange.Snapshot(city,mc,++observed,data)));
        var office=service.office(telegram,city);
        assertThat(office.current()).isTrue();
        assertThat(office.desk().has("projects")).isTrue();
        assertThat(office.desk().toString()).doesNotContain("treasury","invites","members");
        assertThatThrownBy(()->service.desk(telegram,city)).isInstanceOf(AccountFailure.class);
        snapshot("TREASURER");
        assertThat(service.office(telegram,city).desk()).isNull();
        snapshot("RESIDENT");
        assertThatThrownBy(()->service.office(telegram,city)).isInstanceOf(AccountFailure.class);
    }

    @Test void identicalRetriesAndLateAcknowledgementsCannotResolveAnotherApplication() {
        openDesk();
        service.apply(applicant,city,"Готов строить");
        UUID id=service.desk(telegram,city).applications().getFirst().id();
        var request=new MayorActions.Request(UUID.randomUUID(),"APPROVE_APPLICATION",Map.of("application",id.toString()));
        service.action(telegram,city,request);
        assertThatThrownBy(()->service.action(telegram,city,new MayorActions.Request(request.request(),request.kind(),
                Map.of("application",UUID.randomUUID().toString())))).isInstanceOf(AccountFailure.class);
        exchange.exchange(batch(null));
        db.update("UPDATE mayor_action SET created_at=created_at-60000 WHERE id=?",request.request());
        assertThat(service.result(telegram,city,request.request()).status()).isEqualTo("unconfirmed");
        assertThat(exchange.exchange(batch(null)).commands()).isEmpty();
        assertThat(service.desk(telegram,city).applications()).isEmpty();
        assertThatThrownBy(()->service.action(telegram,city,new MayorActions.Request(UUID.randomUUID(),
                "DECLINE_APPLICATION",request.args()))).isInstanceOf(AccountFailure.class);
        exchange.exchange(batch(null,new MayorExchange.Ack(request.request(),"ok")));
        assertThat(service.result(telegram,city,request.request()).status()).isEqualTo("OK");
        assertThat(service.cities(applicant).getFirst().applied()).isFalse();
    }
}
