# Мониторинг RE:CREATED

Все команды выполняются из `platform/analytics`. Используйте Docker Compose с поддержкой [секретов из переменных окружения](https://docs.docker.com/reference/compose-file/secrets/). Основной файл `compose.yaml` должен идти первым, относительно него разрешаются пути.

**По умолчанию Telegram выключен.** Prometheus вычисляет правила локально. Файл `alertmanagers.yaml` содержит пустой список получателей. Контейнер Alertmanager и доступ к секретам бота появляются только при подключении третьего файла Compose.

## Подготовка и запуск

1. Настройте основное приложение по `.env.example`. Сохраните прежний `ANALYTICS_SALT` при работе с существующими данными. Для `METRICS_KEY` задайте отдельный случайный ключ длиной от 32 символов, отличный от `ANALYTICS_ADMIN_KEY`. Удобно использовать 32 случайных байта в шестнадцатеричном представлении.
2. Задайте отдельный длинный пароль `GRAFANA_ADMIN_PASSWORD` в окружении Compose. При пустом значении проверка остановится с ошибкой об отсутствии источника секрета `grafana_admin_password`. [Grafana читает пароль из файла](https://grafana.com/docs/grafana/latest/setup-grafana/configure-docker/#configure-grafana-with-docker-secrets) при создании первой учётной записи. Для уже созданной базы пароль меняют в Grafana.
3. Проверьте конфигурацию. Опция `--quiet` скрывает развёрнутую конфигурацию с подставленными ключами. Ограничьте доступ к файлу окружения и Docker.

```sh
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml config --quiet
```

Команда запуска для настроенного окружения

```sh
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml up -d
```

Откройте [Grafana](http://127.0.0.1:3000/d/recreated-ops) под пользователем `admin`. Порт меняется через `GRAFANA_PORT`. Файлы в `grafana/provisioning` [регистрируют источник и панель](https://grafana.com/docs/grafana/latest/administration/provisioning/) «RE:CREATED · Мониторинг». Для доступа с другой машины используйте SSH-туннель. Из дополнительных сервисов порт на хосте есть только у Grafana, он привязан к `127.0.0.1`.

## Путь данных

- OpenTelemetry Collector Contrib раз в минуту [запрашивает метрики](https://github.com/open-telemetry/opentelemetry-collector-contrib/tree/main/receiver/prometheusreceiver) по адресу `http://dashboard:8787/metrics`. Запрос использует Bearer из `METRICS_KEY`, переходы по редиректам отключены. Ключ администратора и доступ к PostgreSQL сборщику метрик не требуются.
- Prometheus раз в 30 секунд читает `http://otelcol:9464/metrics` и хранит показатели `recreated_*` в томе `prometheus-data`. Grafana обращается к `http://prometheus:9090` по внутренней сети. Том `grafana-data` сохраняет пользователей и настройки.
- Для проверки откройте Explore в Grafana. Запрос `up{job="analytics-collector"}` показывает доступность сборщика, `recreated_sync_ok` отражает состояние загрузки в хранилище. В норме оба равны 1. Запрос `ALERTS{alertstate="firing"}` покажет активные срабатывания.
- Исторические записи участвуют в расчётах хранилища. Графики Prometheus пополняются с момента подключения мониторинга. Дневные значения считаются с полуночи UTC, серверные перцентили относятся к последней доступной часовой сводке, клиентские — к текущему дню. Для этих значений типа gauge используйте исходные ряды без `rate()`.
- Пропуск онлайна означает отсутствие свежего сигнала. При исчезновении ряда [экспортёр](https://github.com/open-telemetry/opentelemetry-collector-contrib/tree/main/exporter/prometheusexporter) может сохранять последнее значение до двух минут. Отчёт также кешируется на минуту. Число потерь отсчитывается от последнего запуска сервера.

## Условия оповещений

| Условие | Сколько должно длиться |
| --- | --- |
| Prometheus не видит сборщик | 2 минуты |
| Сборщик доступен, но нет данных, синхронизация неуспешна или последняя успешная загрузка старше пяти минут | 3 минуты |
| Потерь событий больше, чем десять минут назад | 1 минута |
| За день не менее 30 запусков и доля нештатных завершений от 5% | 10 минут |
| Медиана p95 тика превышает 50 мс в последней часовой сводке | 15 минут |
| D1 или D7 снизился от 10 процентных пунктов между двумя завершёнными семидневными окнами с выборкой от 30 в каждом | 15 минут |

Правила находятся в `rules.yaml`. Потери, запуски, тики и удержание проверяются при `recreated_sync_ok == 1`. При пропуске одной из когорт показатель снижения отсутствует.

## Telegram по отдельному решению оператора

Задайте в окружении Compose `TELEGRAM_BOT_TOKEN` и числовой `TELEGRAM_CHAT_ID`. Третий файл подключает получателя через [file_sd](https://prometheus.io/docs/prometheus/latest/configuration/configuration/#file_sd_config). [Alertmanager читает оба секрета из файлов](https://prometheus.io/docs/alerting/latest/configuration/#telegram_config). Не добавляйте их значения в YAML, Git или командную строку.

Проверка без отправки

```sh
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml -f monitoring/compose.telegram.yaml config --quiet
```

**Следующая команда включит реальные сообщения.** В чат будут уходить статус и фиксированная сводка из правил, включая сообщения о восстановлении. Первая отправка возможна через 30 секунд, напоминания повторяются через четыре часа.

```sh
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml -f monitoring/compose.telegram.yaml up -d
```

Чтобы отключить отправку, сначала остановите Alertmanager с ещё доступными переменными, затем верните Prometheus пустой список получателей. После этого уберите секреты Telegram из окружения.

```sh
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml -f monitoring/compose.telegram.yaml stop alertmanager
docker compose -f compose.yaml -f monitoring/compose.monitoring.yaml up -d --no-deps prometheus
```

## Проверки без запуска сервисов

С локальными утилитами версий из Compose и тестовым значением `METRICS_KEY` выполните

```sh
cd monitoring
otelcol-contrib validate --config ./otelcol.yaml
promtool check config ./prometheus.yaml
promtool test rules ./rules.test.yaml
amtool check-config ./telegram.yaml
```

Тесты проверяют сбой сбора, устаревшие данные, граничные значения, малые когорты и сброс счётчика при перезапуске. Они не требуют доступа к реальным данным, Telegram или Docker.
