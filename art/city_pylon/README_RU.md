# City Pylon — модель для Blockbench

Редактируемая модель городского пилона состоит из 59 кубов, 17 групп и
8 независимо управляемых частей. В исходной позе X/Z занимают диапазон от 1
до 15, Y от 0 до 16. Единица координат равна 1/16 блока. Фасад обращён на
север (−Z). Мод поддерживает четыре направления.

В латунную рамку утоплено стекло размером 10 × 6 с пиктограммой городских
ворот. Под стеклом расположены три лампы и поворотная ручка. В деревянных
боковинах видны две шестерни на общей оси. Верхнее кольцо с меткой вращается
вокруг неподвижного маячка. Пиксельные узоры металла, дерева и стекла
нарисованы для этой модели. Ориентиры собраны в `create_reference_sheet.png`.

## Файлы

- `city_pylon.bbmodel` — Generic Model для Blockbench 5.x, со встроенной текстурой,
  иерархией, pivot и тремя механическими reference-анимациями.
- `city_pylon.png` — основной RGBA-атлас 64×64, включая тёмные выключенные линзы.
- `city_pylon_emissive.png` — RGBA emissive-атлас: цвет светящихся участков,
  прозрачность вне них. Сталь, дерево и латунь полностью прозрачны.
- `preview_front.png`, `preview_isometric.png` — рендеры исходной геометрии
  с примером спокойного активного состояния. Это не скриншоты игры.
- `preview_back.png`, `preview_off.png` — задняя сторона и выключенное состояние.
- `integration_manifest.json` — группы, координаты pivot, пути runtime-частей.
- `runtime/assets/createcityexpansioncore/` — Java JSON-части и обе текстуры
  в структуре ресурсов мода. UV пересчитаны из 64×64 в Java-диапазон 0–16.
- `validation.json` — результаты автоматических проверок.

Открытие: Blockbench → Файл → Открытие модели → `city_pylon.bbmodel`.
Текстура встроена в проект; PNG рядом предназначен для внешнего редактирования
и переноса в ресурсы. Не конвертируйте основной проект в Java Block/Item:
исходником для анимации остаётся Generic Model.

## Полная иерархия групп

```text
city_pylon_root
├── base
├── main_body
├── front_panel
│   ├── screen_frame
│   ├── screen_surface
│   ├── status_lamp_green
│   ├── status_lamp_amber
│   ├── status_lamp_red
│   └── selector_knob
├── top_module
│   ├── top_ring
│   └── top_indicator
├── mechanical_section
│   └── small_gear
├── side_details
└── back_panel
```

## Animation-ready части

| Группа | Pivot в единицах модели | Управление |
|---|---|---|
| `top_ring` | 8, 13.75, 8 | Вращение вокруг Y |
| `small_gear` | 8, 7.5, 8 | Обе шестерни вращаются вокруг X |
| `selector_knob` | 4.5, 4, 1.5 | Короткий поворот вокруг Z |
| `screen_surface` | 8, 9, 2 | Тёмное стекло и светящиеся ворота |
| `status_lamp_green` | 8, 9, 2 | Зелёная лампа |
| `status_lamp_amber` | 8, 9, 2 | Янтарная лампа |
| `status_lamp_red` | 8, 9, 2 | Красная лампа |
| `top_indicator` | 8, 14.75, 8 | Стекло маячка |

Лампы физически отделены от держателей; общая опорная точка не мешает
переключать их материалы независимо. Вращение ламп не предусмотрено.
Никакая из этих восьми групп не включена в `static_body.json`.

## Художественные reference-состояния

Таблица ниже сохраняет задуманный художественный контракт. WARNING, DATA UPDATE
и LEVEL UP не являются реализованными серверными событиями визуализации.
Текущее поведение описано в следующем разделе.

| Состояние | Поведение |
|---|---|
| OFF | Тёмные линзы и стекло, механика остановлена, emissive выключен |
| IDLE | Кольцо 6°/с; шестерня −12°/с; зелёная лампа постоянно; amber-вспышка 0.3 с каждые 4 с; экран едва меняет яркость |
| OPEN | За 0.4 с экран ярче, amber загорается; кольцо плавно ускоряется до 16°/с; зелёная и amber включаются последовательно; возврат после закрытия |
| DATA UPDATE | Amber мягко вспыхивает на 0.35 с |
| WARNING | Красная лампа: 0.7 с ON / 0.7 с OFF; без быстрого стробирования |
| LEVEL UP | 1.6 с: зелёная лампа → экран → верхний индикатор; мягкий пик индикатора; selector поворачивается на −22.5° и возвращается |

Reference-клипы в Blockbench: `idle_mechanical_reference` (60 с, loop),
`open_mechanical_reference` (1.5 с), `level_up_mechanical_reference` (1.6 с).
Они описывают механические движения. Цвет и emissive задаются renderer, а не
Blockbench-треками. OPEN-клип — образец движения; сами reference-клипы
не исполняются в Minecraft.

## Подключение к NeoForge 1.21.1 / Create 6.0.10

Действующая интеграция находится в следующих файлах:

- [CityPylonBlock.java](../../src/main/java/com/example/examplemod/block/CityPylonBlock.java)
  наследует `BaseEntityBlock`, создаёт BlockEntity, использует `RenderShape.MODEL`
  и `HORIZONTAL_FACING`.
- [CityPylonBlockEntity.java](../../src/main/java/com/example/examplemod/block/CityPylonBlockEntity.java)
  хранит и синхронизирует `Active`; фазы механики остаются клиентскими transient-полями.
- [CityPylonModels.java](../../src/main/java/com/example/examplemod/client/render/CityPylonModels.java)
  регистрирует 13 дополнительных моделей, включая emissive-варианты восьми групп.
- [CityPylonRenderer.java](../../src/main/java/com/example/examplemod/client/render/CityPylonRenderer.java)
  рисует подвижные части и индикаторы; регистрация находится в
  [CreateCityExpansionCoreClient.java](../../src/main/java/com/example/examplemod/CreateCityExpansionCoreClient.java).
- [blockstate](../../src/main/resources/assets/createcityexpansioncore/blockstates/city_pylon.json)
  содержит `static_body` для четырёх направлений; [item model](../../src/main/resources/assets/createcityexpansioncore/models/item/city_pylon.json)
  использует `inventory` со всеми частями.

Зелёная лампа и верхний индикатор следуют `Active`; amber мигает декоративно
и горит при открытом окне этого пилона. Красная лампа выключена: отдельный
warning-флаг не реализован. Экран имеет тёмную основу и emissive при `Active`.
Кольцо/шестерня вращаются, селектор реагирует на открытое окно. Скорости и фазовые
переходы нужно оценивать в клиенте: наличие констант в renderer не подтверждает
точные визуальные тайминги. Дальность отсечения renderer — 64 блока.

Контракт ресурсов при дальнейших изменениях:

1. Генератор пишет в `art/city_pylon/runtime/assets`, а действующие ресурсы лежат
   в `src/main/resources/assets`. После согласованного изменения перенести и
   проверить нужные файлы; генератор сам не обновляет рабочую интеграцию.
2. Сохранять регистрацию BlockEntity/renderer и дополнительных моделей.
3. Направить blockstate на `createcityexpansioncore:block/city_pylon/static_body`.
   Оставить обычный model render shape, чтобы базовый корпус рисовался миром.
   Renderer рисует только восемь отдельных частей. Не рисовать static_body
   ещё раз через BER.
4. Для предмета использовать parent
   `createcityexpansioncore:block/city_pylon/inventory`. Только inventory-модель
   содержит все части в исходной позе: это намеренный неподвижный item fallback.
5. Зарегистрировать загрузку каждой дополнительной модели на клиенте; JSON,
   не связанный с blockstate, не следует считать автоматически загруженным.
   При использовании Create PartialModel перечислить восемь ресурсов явно.
6. Применять к каждой подвижной части transform вокруг pivot из manifest:
   `translate(pivot / 16) → rotate → translate(-pivot / 16)`.
   Координаты частичных моделей абсолютные, в системе блока, не локальные.
   Повороты диагональных зубьев на 45° уже входят в JSON.
7. Сначала рисовать непрозрачные части, затем активные слои `_emissive`.
   Генератор выносит светящиеся грани по X/Z на 0.01 единицы перед стеклом
   и задаёт полную яркость через `neoforge_data` только этим слоям.
8. `Active` приходит с сервера. Для будущих WARNING, DATA UPDATE и LEVEL UP
   потребуется реальная привязка к событиям; декоративный таймер её не заменяет.
9. Сохранять одинаковый поворот static-body blockstate и BER вокруг центра
   блока (8, 0, 8). Исходная ориентация модели — NORTH (−Z).

Стекло расположено на Z=1.875, X=3…13, Y=6…12. Пиктограмма встроена
в текстуру. Коллизия и область выбора сохранили прежние размеры в
`CityPylonBlock.SHAPE`, выступы механизма в них не включены.

## Проверка и воспроизведение

Генератор проверяет UUID, размеры, границы UV, разбиение на статичные и
динамические части, габариты механики при полном обороте с шагом в 1° и
ход селектора до ±22.5°. После переноса ресурсов проверьте соответствие
осей в `CityPylonRenderer` и опорных точек в `CityPylonModels` манифесту.
[Первоначальный аудит](../../docs/audit-2026-11-02/TOOLS_ART_AUDIT_RU.md)
относится к предыдущей модели.

Генератор: `tools/build_city_pylon.py` в корне репозитория, Python 3 + Pillow
и numpy. Он создаёт модель, атласы, части и программные превью. После ручного
редактирования в Blockbench не запускайте генератор поверх изменённого проекта
без сохранения копии: генератор воспроизводит исходную авторскую версию.

```powershell
python tools/build_city_pylon.py
```

Структура bbmodel 5.0 сверена с
[официальной документацией Blockbench](https://www.blockbench.net/wiki/docs/bbmodel/).
