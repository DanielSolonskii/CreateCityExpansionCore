package dev.createserver.backend.miniapp;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InteractiveAtlasTest {
    @TempDir Path temp;
    final JsonMapper json=JsonMapper.builder().build();
    @Test void movementIsFilteredByVerifiedIdentityDimensionAndFreshness() throws Exception{
        var map=mock(CityMapController.class);var db=mock(JdbcTemplate.class);
        var city=UUID.randomUUID();var owner=UUID.randomUUID();var other=UUID.randomUUID();
        when(map.map(10L,city)).thenReturn(json.readTree("{\"dimension\":\"minecraft:overworld\"}"));
        doReturn(List.of(owner)).when(db).query(anyString(),any(RowMapper.class),eq(10L));
        var file=temp.resolve("positions");var api=new InteractiveAtlasController(map,json,db,temp,file);
        var viewers=Map.of(owner,List.of(Map.of("label","Visible","dim","minecraft:overworld"),Map.of("label","Wrong dimension","dim","minecraft:the_nether")),
            other,List.of(Map.of("label","Private","dim","minecraft:overworld")));
        Files.writeString(file,json.writeValueAsString(Map.of("time",System.currentTimeMillis(),"viewers",viewers,"rails",List.of())));
        assertThat(json.writeValueAsString(api.live(10L,city))).contains("Visible").doesNotContain("Private","Wrong dimension");
        Files.writeString(file,json.writeValueAsString(Map.of("time",1,"viewers",viewers)));
        assertThatThrownBy(()->api.live(10L,city)).hasMessage("CITY_MAP_UNAVAILABLE");
    }
}
