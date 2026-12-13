# Лабораторная работа № 5. Jenkins

Jenkins собирает Spring Boot приложение, проверяет его и публикует JAR в Nexus.
Второе задание скачивает эту сборку и разворачивает ее через Ansible на отдельном Debian-сервере.

```text
GitHub ──► lab-5-build ──► Nexus (app.jar)
               │                  │
               │ версия и SHA-256 │ скачать JAR
               ▼                  ▼
           lab-5-deploy ◄─────────┘
               │ Ansible по SSH
               ▼
              app ──► GET /health
```

## Запуск

Нужны Docker с Compose, Python 3.9+, Git, curl, ssh-keygen и доступ в интернет.
На тестовом стенде Docker выделено 8 ГБ памяти. На Apple Silicon нужна поддержка
образов `linux/amd64` для Nexus OSS 3.76.1.
При запуске на Linux с обычным Docker используйте пользователя с UID 1000, чтобы Jenkins мог читать файлы секретов с правами `0600`.

```bash
git clone --branch lab-5 https://github.com/Catwithraincoat/jenkins-lab-5.git
cd jenkins-lab-5
./scripts/up.sh
./scripts/build.sh
```

[up.sh](scripts/up.sh) запускает контейнеры, создает пароли и пару SSH-ключей.
[configure.py](scripts/configure.py) настраивает проект SonarQube, репозиторий Nexus и пользователя для публикации.
При старте Jenkins выполняет [init.groovy](jenkins/init.groovy) и создает два задания Pipeline script from SCM.

[build.sh](scripts/build.sh) запускает `lab-5-build` через Jenkins CLI, выводит лог, ждет завершения обоих заданий и запрашивает `/health`.
То же задание можно запустить кнопкой **Build Now** в Jenkins. При первом запуске Maven скачает зависимости, а Ansible установит Java на сервер.

## Где посмотреть результат

| Сервис | Что открыть | Пароль пользователя `admin` |
| --- | --- | --- |
| [Jenkins](http://127.0.0.1:8090/) | [Сборка](http://127.0.0.1:8090/job/lab-5-build/), [Allure](http://127.0.0.1:8090/job/lab-5-build/lastSuccessfulBuild/allure/), [деплой](http://127.0.0.1:8090/job/lab-5-deploy/) | `cat .lab/jenkins-password` |
| [SonarQube](http://127.0.0.1:9000/dashboard?id=spring-health) | Quality Gate, замечания и покрытие кода | `cat .lab/sonar-admin-password` |
| [Nexus](http://127.0.0.1:8081/#browse/browse:lab-releases) | Browse → lab-releases → spring-health → версия → app.jar | `cat .lab/nexus-admin-password` |
| [Приложение](http://127.0.0.1:8085/health) | Статус и версия запущенного приложения | Вход свободный |

```bash
docker compose ps
docker compose exec app supervisorctl status
curl -i http://127.0.0.1:8085/health
```

У процессов `sshd` и `spring` должен быть статус `RUNNING`. Приложение отвечает HTTP 200.
В поле `version` приходит номер сборки Jenkins и 12 символов хеша коммита из Git.

```json
{"status":"UP","application":"lab-5","version":"1-619769f57fd6"}
```

## Что выполняют задания

### [lab-5-build](jenkins/Jenkinsfile.build)

1. Проверяет Java 21, Maven и Git, забирает исходники из ветки `lab-5`.
2. Компилирует [приложение](app/src/main/java/example/health) и запускает [тесты JUnit](app/src/test/java/example/health/HealthControllerTest.java). Тесты проверяют настройки по умолчанию, подстановку имени и версии, HTTP-статус и JSON.
3. В блоке `post / always` публикует результаты JUnit и генерирует отчет Allure, в том числе при падении теста.
4. Собирает исполняемый JAR, запускает анализ SonarQube с отчетом JaCoCo и ждет решения Quality Gate. При ошибке проверки публикация и деплой пропускаются.
5. Вычисляет SHA-256 и отправляет JAR в hosted RAW репозиторий по пути `lab-releases/spring-health/<RELEASE_ID>/app.jar`. Nexus запрещает перезапись версии.
6. Передает `RELEASE_ID` и `SHA256` заданию деплоя и ждет его завершения. При ошибке деплоя сборка также завершается с ошибкой.

### [lab-5-deploy](jenkins/Jenkinsfile.deploy)

1. Проверяет формат параметров. В отдельном рабочем каталоге скачивает JAR из Nexus и сверяет контрольную сумму до подключения к серверу.
2. Забирает [playbook](ansible/site.yml) и [роль app](ansible/roles/app) из того же коммита, из которого собран JAR.
3. Подключается к контейнеру `app` по SSH. Ansible проверяет окружение, устанавливает Java 21, создает системного пользователя `spring`, копирует JAR, конфигурацию и скрипт запуска. Процессом управляет Supervisor.
4. Ждет ответа `/health` и сверяет статус, имя приложения и версию с параметрами деплоя.

Для повторного деплоя или возврата к предыдущей версии откройте **Console Output** нужной сборки и найдите строку `RELEASE_ID=… SHA256=…`.
В задании **lab-5-deploy → Build with Parameters** укажите оба значения.
Повторная установка той же версии на исправный сервер должна завершиться с `changed=0`.

## Проверка на чистом стенде

Проверено из [коммита 619769f](https://github.com/Catwithraincoat/jenkins-lab-5/commit/619769f57fd69eba71c6d8f9072f08f461c735d4) с пустыми томами Docker.
До первого деплоя на сервере приложения работал только SSH, Java отсутствовала.

| Проверка | Результат |
| --- | --- |
| JUnit и Allure | 4 теста прошли, пропущенных нет |
| SonarQube | Quality Gate пройден, покрытие 70%, замечаний нет |
| Nexus | Файл `spring-health/1-619769f57fd6/app.jar` размером 20 173 863 байта |
| Первый деплой | 8 изменений, HTTP 200, версия `1-619769f57fd6` |
| Передача неверной контрольной суммы SHA-256 | Задание остановилось до запуска Ansible, предыдущая версия продолжила работу |
| Повторный деплой правильной сборки | 0 изменений, 0 ошибок |

<details>
<summary>Выдержки из логов Jenkins</summary>

**Сборка**

```text
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
Allure report was successfully generated.
[INFO] QUALITY GATE STATUS: PASSED - View details on http://sonar:9000/dashboard?id=spring-health
RELEASE_ID=1-619769f57fd6 SHA256=7b01f693f0ef1ec1f83bf42de526695296e001cd0c5326f8b5fede61a0159ac7
Build lab-5-deploy #1 completed: SUCCESS
Completed lab-5-build #1 : SUCCESS
```

**Первый деплой**

```text
app.jar: OK
app                        : ok=14   changed=8    unreachable=0    failed=0    skipped=2    rescued=0    ignored=0
{"status":"UP","application":"lab-5","version":"1-619769f57fd6"}
Finished: SUCCESS
```

**Проверка с неверной суммой**

```text
app.jar: FAILED
Stage "Run Ansible" skipped due to earlier failure(s)
Finished: FAILURE
```

**Повторный деплой**

```text
app.jar: OK
app                        : ok=14   changed=0    unreachable=0    failed=0    skipped=1    rescued=0    ignored=0
{"status":"UP","application":"lab-5","version":"1-619769f57fd6"}
Finished: SUCCESS
```

</details>

## Остановка и повторный запуск

```bash
docker compose stop
./scripts/up.sh
```

Команда `docker compose down` удаляет контейнеры, в том числе сервер с приложением.
После нее выполните обе команды запуска. Именованные тома сохраняют задания, отчеты и артефакты.
Скрипт `up.sh` пересоздает контейнер Jenkins для обновления учетных данных, поэтому выполняйте его между сборками.
Сохраняйте каталог `.lab` вместе с томами. В нем находятся локальные пароли и ключи, в Git он не попадает.

Порты можно менять через переменные окружения `JENKINS_PORT`, `SONAR_PORT`, `NEXUS_PORT` и `APP_PORT`. Задайте их через `export` до запуска скриптов.

Стенд рассчитан на локальную демонстрацию. Порты привязаны к `127.0.0.1`, Jenkins выполняет задания доверенной ветки на встроенном узле.
При работе с собственным форком перед запуском укажите его HTTPS-адрес в `LAB_REPOSITORY` и ветку в `LAB_BRANCH`.
