package dev.createserver.backend.miniapp;

import dev.createserver.backend.account.AccountFailure;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CityMapControllerTest {
    @Test void accessFollowsCurrentMembershipEvenWhenFileExists(@TempDir Path directory) throws Exception {
        var service=mock(CompanionService.class);
        var map=new CityMapController(service,JsonMapper.builder().build(),directory);
        var id=UUID.randomUUID();
        var city=new CompanionService.CityView(id,"Test","OWNER",1,1,2500,List.of());
        var member=new CompanionService.Account("player",false,null,"",null,"CURRENT",null,List.of(city),List.of(),List.of(),null);
        var outsider=new CompanionService.Account("other",false,null,"",null,"CURRENT",null,List.of(),List.of(),List.of(),null);
        var stale=new CompanionService.Account("player",false,null,"",null,"STALE",null,List.of(city),List.of(),List.of(),null);
        Files.writeString(directory.resolve(id+".json"),"{\"id\":\""+id+"\",\"plots\":[[0,0]]}");
        when(service.account(1)).thenReturn(member,stale,outsider);
        when(service.account(2)).thenReturn(outsider);
        assertThat(map.map(1,id).get("id").asText()).isEqualTo(id.toString());
        assertThatThrownBy(()->map.map(2,id)).isInstanceOf(AccountFailure.class).hasMessage("CITY_MAP_NOT_FOUND");
        assertThatThrownBy(()->map.map(1,id)).hasMessage("CITY_MAP_UNAVAILABLE");
        assertThatThrownBy(()->map.map(1,id)).hasMessage("CITY_MAP_NOT_FOUND");
    }
}
