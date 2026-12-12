package com.example.examplemod.sound;

import com.example.examplemod.CreateCityExpansionCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.neoforge.common.util.DeferredSoundType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Регистрация звуковых событий мода.
 *
 * <p>Идентификаторы в точности соответствуют ключам в
 * {@code assets/createcityexpansioncore/sounds.json}: id события
 * {@code createcityexpansioncore:ui.button_press} ссылается на сэмплы
 * {@code createcityexpansioncore:ui/button_press_01..03}.
 *
 * <p>Здесь только объявления. Воспроизведение живёт в
 * {@code com.example.examplemod.client.sound} и строго на клиенте.
 *
 * <p>Громкость не задаётся здесь: она уже зашита в sounds.json
 * (тихий микс), а множители живут в местах вызова.
 */
public final class ModSounds {

    public static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, CreateCityExpansionCore.MODID);

    public static final SoundType PLACE_MINE_POWER_PORT = metalPlacement("mine_power_port");
    public static final SoundType PLACE_MINE_CONTROLLER = metalPlacement("mine_controller");
    public static final SoundType PLACE_MINE_FRAME = metalPlacement("mine_frame");
    public static final SoundType PLACE_TECHNICAL_BLOCK = metalPlacement("technical_block");
    public static final SoundType PLACE_CONTROL_BLOCK = metalPlacement("control_block");
    public static final SoundType PLACE_MINE_GATEWAY = metalPlacement("mine_gateway");
    public static final SoundType PLACE_TECHNICAL_SCREEN = metalPlacement("technical_screen");
    public static final SoundType PLACE_TRANSPORT_REGISTRATION_TERMINAL = metalPlacement("transport_registration_terminal");
    public static final SoundType PLACE_CHUNK_LOADER = metalPlacement("chunk_loader");
    public static final SoundType PLACE_CARGO_ROUTER = metalPlacement("cargo_router");
    public static final SoundType PLACE_CARGO_TICKER = metalPlacement("cargo_ticker");
    public static final SoundType PLACE_CUSTOMS_BUFFER = metalPlacement("customs_buffer");

    private static SoundType metalPlacement(String blockName) {
        var placement = sound("block.place." + blockName);
        var metal = SoundType.METAL;
        return new DeferredSoundType(metal.getVolume(), metal.getPitch(),
                metal::getBreakSound, metal::getStepSound, placement, metal::getHitSound, metal::getFallSound);
    }

    private ModSounds() {
    }

    private static DeferredHolder<SoundEvent, SoundEvent> sound(String id) {
        return SOUNDS.register(id, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, id)
        ));
    }

    /*
     * =========================================
     * UI
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> CLIMATE_HUM = sound("climate.hum");
    public static final DeferredHolder<SoundEvent, SoundEvent> CLIMATE_ARC = sound("climate.arc");

    public static final DeferredHolder<SoundEvent, SoundEvent> UI_BUTTON_PRESS = sound("ui.button_press");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_BUTTON_CONFIRM = sound("ui.button_confirm");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_BUTTON_DENY = sound("ui.button_deny");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_TAB_SWITCH = sound("ui.tab_switch");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_MODAL_OPEN = sound("ui.modal_open");
    public static final DeferredHolder<SoundEvent, SoundEvent> UI_MODAL_CLOSE = sound("ui.modal_close");

    /*
     * =========================================
     * CITY PYLON
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_BOOT_START = sound("pylon.boot_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_IDLE_HUM = sound("pylon.idle_hum");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_MECHANISM = sound("pylon.mechanism");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_RELAY_TICK = sound("pylon.relay_tick");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_SCREEN_WAKE = sound("pylon.screen_wake");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_SCREEN_SLEEP = sound("pylon.screen_sleep");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_ACTIVITY = sound("pylon.activity");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_WARNING = sound("pylon.warning");
    public static final DeferredHolder<SoundEvent, SoundEvent> PYLON_LEVEL_UP = sound("pylon.level_up");

    /*
     * =========================================
     * MAGNETIC ANALYZER
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_OPEN = sound("analyzer.open");
    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_SCAN_START = sound("analyzer.scan_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_SCAN_LOOP = sound("analyzer.scan_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_PING = sound("analyzer.ping");
    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_DEPOSIT_FOUND = sound("analyzer.deposit_found");
    public static final DeferredHolder<SoundEvent, SoundEvent> ANALYZER_NO_DEPOSIT = sound("analyzer.no_deposit");

    /*
     * =========================================
     * INDUSTRIAL MINE
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_CONTROLLER_BOOT = sound("mine.controller_boot");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_DRILL_START = sound("mine.drill_start");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_DRILL_LOOP = sound("mine.drill_loop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_DRILL_STOP = sound("mine.drill_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_EMERGENCY_STOP = sound("mine.emergency_stop");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_POWER_CONNECT = sound("mine.power_connect");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_POWER_DISCONNECT = sound("mine.power_disconnect");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_POWER_UNSTABLE = sound("mine.power_unstable");
    public static final DeferredHolder<SoundEvent, SoundEvent> MINE_GATEWAY_ITEM = sound("mine.gateway_item");

    /*
     * =========================================
     * DISPATCHER KEY
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> DISPATCHER_USE = sound("dispatcher.use");
    public static final DeferredHolder<SoundEvent, SoundEvent> DISPATCHER_REGISTER_SUCCESS = sound("dispatcher.register_success");
    public static final DeferredHolder<SoundEvent, SoundEvent> DISPATCHER_REGISTER_FAIL = sound("dispatcher.register_fail");

    /*
     * =========================================
     * RAILWAY
     * =========================================
     */

    /*
     * =========================================
     * ECONOMY
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> ECONOMY_LISTING_CREATE = sound("economy.listing_create");

    /*
     * =========================================
     * CONTRACTS
     * =========================================
     */

    /*
     * =========================================
     * WAREHOUSE
     * =========================================
     */

    /*
     * =========================================
     * CITY / PROJECT
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> CITY_CREATE = sound("city.create");
    public static final DeferredHolder<SoundEvent, SoundEvent> CITY_DEVELOPMENT_CONFIRM = sound("city.development_confirm");
    public static final DeferredHolder<SoundEvent, SoundEvent> PROJECT_COMMISSION = sound("project.commission");

    /*
     * =========================================
     * SYSTEM
     * =========================================
     */

    public static final DeferredHolder<SoundEvent, SoundEvent> SYSTEM_ERROR = sound("system.error");
}
