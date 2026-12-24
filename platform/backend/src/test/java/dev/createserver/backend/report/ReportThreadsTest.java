package dev.createserver.backend.report;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReportThreadsTest {
    @Test void routesOnlyGameReports() {
        var routes = new ReportThreads(10, 20, 30);
        assertEquals(10, routes.resolve(829, "[Баг] Не работает\nпоезд"));
        assertEquals(20, routes.resolve(829, "[Жалоба на игрока] Нужна проверка"));
        assertEquals(30, routes.resolve(829, "[Другое] Помогите"));
        assertEquals(30, routes.resolve(829, "Старый клиент"));
        assertEquals(829, routes.resolve(829, null));
        assertEquals(829, new ReportThreads(0,0,0).resolve(829, "[Баг] Поезд"));
        assertThrows(IllegalArgumentException.class, () -> new ReportThreads(10,20,0));
        assertThrows(IllegalArgumentException.class, () -> new ReportThreads(10,20,10));
    }
}
