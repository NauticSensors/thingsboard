# ThingsBoard Upgrade Guide

Dit document beschrijft hoe je de NauticSensors ThingsBoard-fork (`bluestar-4.3`) upgradet naar een nieuwe upstream release.

## Overzicht

NauticSensors onderhoud een fork van [thingsboard/thingsboard](https://github.com/thingsboard/thingsboard) met custom patches. Bij een nieuwe ThingsBoard release rebasen we onze patches op de nieuwe versie, bouwen we Docker images (`tb-node`, `tb-web-ui` en `tb-http-transport`), en deployen we via Helm.

**Belangrijk — upgrade-volgorde:**
ThingsBoard releases bevatten database-migraties die sequentieel uitgevoerd moeten worden. Je kunt **geen versies overslaan**. Als er tussenliggende releases zijn (bijv. 4.2.x → 4.3.0 → 4.3.1), moet elke versie doorlopen worden voor de DB-migraties. De tussenliggende stappen kunnen met officiële ThingsBoard Docker images (geen custom fork nodig). Alleen de laatste stap gebruikt onze custom fork.

**Uitzondering — patch releases binnen dezelfde minor:**
Voor patch releases (bijv. 4.3.1.2 → 4.3.1.8) is **geen `UPGRADE_TB=true` nodig, en het mag ook niet**: de upgrade validator accepteert alleen cross-minor upgrades (bijv. 4.2.x → 4.3.x) en weigert een database die al op dezelfde minor staat. Patch releases kunnen wel kleine schemawijzigingen bevatten. Die past tb-core zelf toe bij de start, zodat je in één stap naar de laatste patch kunt. Zie [Patch-upgrade binnen dezelfde minor](#patch-upgrade-binnen-dezelfde-minor).

## Huidige setup

| Component | Waarde |
|---|---|
| Fork repo | `git@github.com:NauticSensors/thingsboard.git` |
| Branch | `bluestar-4.3` (gebaseerd op `release-4.3`) |
| Upstream | `https://github.com/thingsboard/thingsboard.git` |
| Docker registry | `registry.local.nauticsensors.com/bluestar/` |
| Helm chart | `homelab-infra/apps/helm/thingsboard/thingsboard-cluster/` |
| Cluster-runbook | `homelab-infra/apps/helm/thingsboard/UPGRADE-RUNBOOK.md` (back-up, uitvoering, verificatie, rollback) |
| Laatste upgrade | 4.3.1.9 op 23 december 2026, tag `bluestar-v4.3.1.9-bluestar.1` |

## Custom patches

Deze patches moeten behouden blijven bij elke upgrade:

1. **Server Attribute Substitution** — `${ss:attributeName}` pattern in alarm details
   - Bestand: `rule-engine/.../profile/AlarmState.java` (`resolveAttributePatterns()`)
   - Zie [README.md](./README.md) voor details

2. **BlueStar branding** — Logo en e-mail templates

3. **Eigen vertalingen voor dashboards** — de web-UI laadt na het inloggen de tenant-resource `custom-translations.json` (type JS module) en voegt die toe aan de vertalingen van elke taal; ook de dashboardtitel in de kop, de dashboardkeuze en het dashboardoverzicht gaan door `customTranslate`
   - Bestanden: `ui-ngx/src/app/core/translate/custom-translations.ts`, `translate-default-loader.ts`, `core/auth/auth.service.ts` (`loadCustomTranslations()`), `dashboard-routing.module.ts`, `dashboard-select*.component.html`, `dashboards-table-config.resolver.ts`
   - De inhoud komt uit bluestar (`provision -o translations`)

4. **Notificatie in de taal van de ontvanger** — een notificatiesjabloon kan vertalingen hebben: sjablonen van hetzelfde type met de naam van het sjabloon plus een taalcode tussen vierkante haken (`Nieuwe waarschuwing [de]`). Een ontvanger met die taal in zijn profiel (`additionalInfo.lang` van de gebruiker, bijv. `de_DE`) krijgt de vertaling; ieder ander het sjabloon zelf
   - Bestanden: `application/.../notification/NotificationTemplateTranslations.java`, `NotificationProcessingContext.java`, `DefaultNotificationCenter.java` (met tests)
   - De sjablonen en hun vertalingen komen uit bluestar (`notification -o provision`)

5. **Nieuwere bibliotheken dan upstream** — `<tomcat.version>` in `pom.xml` staat op 10.1.63 (upstream 4.3.1.9: 10.1.61). Vier commits van `upstream/release-4.3` van na de tag `v4.3.1.9` zijn met `git cherry-pick -x` overgenomen (PostgreSQL-driver, Conscrypt, Node-base-image en Tomcat 10.1.62)
   - Vervalt zodra de doelversie deze versies of nieuwere bevat. Vergelijk bij elke upgrade: `git show v<doelversie>:pom.xml | grep -E 'tomcat.version|postgresql.version|conscrypt'`
   - Omdat Tomcat ook in de HTTP-transport zit, bouwen we sinds 4.3.1.9 ook `tb-http-transport` zelf (module `msa/transport/http`)

6. **Inlogpagina met alleen NauticSensors ID** — zolang er een OAuth2-client is, toont `/login` hetzelfde als de app: een welkomsttekst en één knop, zonder het formulier voor e-mailadres en wachtwoord. Beheerders vinden dat formulier op `/login?admin`. Zonder OAuth2-client staat het formulier er gewoon. Het logo linkt naar nauticsensors.com
   - Bestanden: `ui-ngx/src/app/modules/login/pages/login/login.component.*` en de teksten `login.welcome-title`, `login.welcome-text` en `login.sign-in-or-create-account` in `locale.constant-{nl_NL,nl_BE,de_DE,en_US}.json` (andere talen vallen terug op Engels)
   - De teksten zijn gelijk aan die van de app (`loginWelcomeTitle`, `loginWelcomeText`, `loginOrCreateAccount`)
   - Dit verbergt alleen het formulier: inloggen met een wachtwoord via de API blijft werken
7. **Eerste login en langzame login via Keycloak** — ThingsBoard mag zelf geen gebruikers aanmaken (`allowUserCreation=false`); dat doet tb-messages (bluestar) na het Keycloak-event. Bij een eerste login via Google of Microsoft loopt dat gelijk op met de login en was de gebruiker er soms een halve seconde te laat: `User not found`
   - De login wacht maximaal 10 s tot de gebruiker er is: `security.oauth2.userLookupTimeoutMs` / `SECURITY_OAUTH2_USER_LOOKUP_TIMEOUT_MS` (`0` = niet wachten)
   - Een login mag 30 minuten duren in plaats van 3, zodat er tijd is om te registreren en het e-mailadres te bevestigen: `security.oauth2.authorizationRequestTimeoutSec` / `SECURITY_OAUTH2_AUTHORIZATION_REQUEST_TIMEOUT_SEC`. Daarna: `[authorization_request_not_found]`. Keycloak heeft eigen limieten, zie "Time limits" in de README van `keycloak-theme`
   - Bestanden: `application/.../security/auth/oauth2/AbstractOAuth2ClientMapper.java` (`waitForUser()`), `HttpCookieOAuth2AuthorizationRequestRepository.java`, `thingsboard.yml` (met tests)

8. **Pushmelding naar elke telefoon van een gebruiker** — geeft één telefoon een fout, dan krijgen de andere telefoons van die gebruiker de melding toch. Upstream stopt bij de eerste fout. De fout staat daarna nog steeds in de statistiek van het notificatieverzoek
   - Bestand: `application/.../notification/channels/MobileAppNotificationChannel.java` (met test)

> **Tip:** Na elke upgrade, controleer of upstream patches heeft overgenomen die onze customizations overbodig maken (zoals gebeurd is met `${alarmOriginatorLabel}` en `${details.*}` in 4.3).

## Patch-upgrade binnen dezelfde minor

Dit is het korte pad. Het is voor het laatst gebruikt bij 4.3.1.8 → 4.3.1.9 op 23 december 2026. Stap 4 (tussenliggende migraties) vervalt hierbij volledig.

### Hoe het werkt

Bij elke start van **tb-core** draait de klasse `SystemPatchApplier`. Die neemt een advisory lock in PostgreSQL en vergelijkt `tb_schema_settings.schema_version` met de versie van het image. Is het image nieuwer binnen dezelfde minor, dan gebeurt het volgende:

1. De LTS-migraties uit `application/src/main/data/upgrade/lts/<versie>/schema_update.sql` worden in volgorde toegepast, met per versie een eventuele Java-stap.
2. De SQL-views worden ververst.
3. De systeemwidgets, -bundels en -afbeeldingen worden bijgewerkt.

Daarna start de core gewoon door. Er is geen aparte upgrade-run en de pod stopt niet tussendoor.

Bij 4.3.1.2 → 4.3.1.8 waren dat de migraties 4.3.1.3 (tabel `iot_hub_installed_item`, en vier verouderde systeem-widgetbundels verwijderd) en 4.3.1.6 (tabel `tb_cluster`). Samen duurde dat ongeveer 8 seconden. De schemawijzigingen waren additief. De rollback naar het vorige image is vooraf getest op een demodatabase.

### Stappen

1. Rebase `bluestar-4.3` op de upstream-tag van de doelversie en bouw de drie images voor `linux/amd64` (stap 2).
2. Push de images en controleer dat ze in de registry staan. De workloads hebben `imagePullPolicy: Always`: zonder image blijft de nieuwe core-pod in `ImagePullBackOff` hangen en ligt ThingsBoard stil.
3. Maak een database-backup (stap 3).
4. Werk in `homelab-infra` de tags in `values.yaml` en `appVersion` in `Chart.yaml` bij (stap 5). Laat `UPGRADE_TB` op `"false"` staan.
5. Controleer met `helm diff` dat alleen de image-regels wijzigen en deploy met `-f values.yaml`.
6. Volg het log van de core. Verwachte regels, in deze volgorde:
   ```
   Version increased from 4.3.1.2 to 4.3.1.8
   Applied LTS migration 4.3.1.3
   Applied LTS migration 4.3.1.6
   Updated sql database views
   System data patch update completed successfully
   ```
7. Verifieer (stap 6) en rond af (stap 7).

Het cluster-runbook in `homelab-infra` beschrijft daarnaast hoe je tijdens de herstart geen metingen verliest, hoe je de configuratie vooraf en achteraf vergelijkt en hoe de rollback werkt.

## Stap 1 — Upgrade-pad bepalen

Voordat je begint, bepaal welke tussenliggende releases er zijn. ThingsBoard DB-migraties moeten **per versie sequentieel** worden uitgevoerd.

### Upstream fetchen

```bash
cd thingsboard

# Upstream remote configureren (eenmalig)
git remote add upstream https://github.com/thingsboard/thingsboard.git

git fetch upstream --tags
```

### Beschikbare releases bekijken

```bash
# Tags in de 4.3.x reeks
git tag -l 'v4.3*' | sort -V

# Versie van de upstream release-4.3 branch
git show upstream/release-4.3:pom.xml | grep '<version>' | head -1
```

### Upgrade-pad vastleggen

Lijst alle versies op tussen je huidige en de doelversie. Voorbeeld:

| Stap | Versie | Image | Doel |
|------|--------|-------|------|
| 1 | 4.3.1 | `thingsboard/tb-node:4.3.1` (officieel) | DB-migraties |
| 2 | 4.3.1.1 | `registry.local.nauticsensors.com/bluestar/tb-node:4.3.1.1` (fork) | Finale versie |

> **Let op:** Tussenliggende stappen gebruiken de **officiële ThingsBoard Docker images** van Docker Hub. Alleen de laatste stap gebruikt onze custom fork.

## Stap 2 — Custom fork bouwen (kan parallel met stap 3)

Bouw alvast de custom fork van de **doelversie** (de laatste stap in het upgrade-pad). Dit kan parallel met het uitvoeren van de tussenliggende DB-migraties.

### Rebase op nieuwe versie

**Patch upgrade** (bijv. 4.3.0 → 4.3.1) — blijft op dezelfde branch:

```bash
git checkout bluestar-4.3
git rebase upstream/release-4.3
```

**Minor/major upgrade** (bijv. 4.3 → 4.4) — nieuwe branch:

```bash
git checkout bluestar-4.3
git checkout -b bluestar-4.4
git rebase upstream/release-4.4
```

### Conflicts oplossen

Verwacht conflicts in:
- `AlarmState.java` — onze `resolveAttributePatterns()` method
- Branding-bestanden (logo, e-mail templates)
- `pom.xml` — als we de versie handmatig hadden aangepast

Bij elk conflict:
1. Bekijk of upstream onze wijziging heeft overgenomen → dan de upstream versie accepteren
2. Zo niet → onze patch opnieuw toepassen bovenop de upstream code
3. `git rebase --continue` na elk opgelost conflict

### Versie controleren

```bash
grep '<version>' pom.xml | head -1
```

De versie wordt bepaald door upstream (bijv. `4.3.1.1`). Pas deze **niet** handmatig aan.

### Bouwen

**Vereist: Java 17** — Gradle 7.3.3 (gebruikt door de packaging modules) is niet compatible met Java 21+. Gebruik SDKMAN om te switchen:

```bash
sdk use java 17.0.13-tem
```

Bouw alleen de modules die we nodig hebben (`tb-node`, `web-ui` en `transport/http`):

```bash
DOCKER_CLI_EXPERIMENTAL=enabled DOCKER_BUILDKIT=0 \
  mvn -T0.8C license:format clean install -DskipTests -Ddockerfile.skip=false \
  -pl msa/web-ui,msa/tb-node,msa/transport/http -am
```

Dit bouwt Docker images lokaal als `thingsboard/tb-node:<versie>`, `thingsboard/tb-web-ui:<versie>` en `thingsboard/tb-http-transport:<versie>`.

> **Let op:** Een volledige build (`mvn ... clean install` zonder `-pl`) kan falen op `js-executor` en `monitoring` modules door Gradle-incompatibiliteit. Die modules gebruiken we niet (we draaien de officiële Docker Hub images ervoor).

### Images voor amd64 bouwen op een Apple Silicon-Mac

Het recept hierboven (`-Ddockerfile.skip=false`) bouwt images voor de architectuur van de bouwmachine. Op een Apple Silicon-Mac is dat `arm64`, terwijl de k3s-nodes `amd64` zijn. Bouw daar eerst de Docker-contexten met Maven en daarna de images met `docker buildx`. Zo is 4.3.1.8 gebouwd.

Nodig: JDK 17 (bijv. `brew install openjdk@17`), Maven 3.9 en Docker met buildx.

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
cd thingsboard

# 1. Docker-contexten bouwen: msa/web-ui/target, msa/tb-node/target en msa/transport/http/target
mvn -B -ntp -T4 clean install -DskipTests -Dlicense.skip=true -pl msa/web-ui,msa/tb-node,msa/transport/http -am
mvn -B -ntp install -DskipTests -Dlicense.skip=true -pl msa/tb-node,msa/transport/http
```

- Zonder Rosetta eindigt het eerste commando na ongeveer 8 minuten met `BUILD FAILURE` in `msa/web-ui`, bij `yarn pkg`. Dat is onschadelijk: het image gebruikt die binary niet en de context `msa/web-ui/target` is dan compleet. Maven slaat door de fout wel `msa/tb-node` en `msa/transport/http` over. Het tweede commando maakt die contexten alsnog.
- `-Dlicense.skip=true` vervangt `license:format`, zodat de werkboom ongewijzigd blijft.

```bash
VERSION=4.3.1.9-bluestar.1  # upstream-versie plus het volgnummer van onze build
REG=registry.local.nauticsensors.com/bluestar
REV=$(git rev-parse HEAD)

# 2. Images bouwen voor amd64, direct met de registry-tag
docker buildx build --platform linux/amd64 --provenance=false --sbom=false --load \
  --label "org.opencontainers.image.revision=$REV" --label "org.opencontainers.image.version=$VERSION" \
  --label "org.opencontainers.image.source=https://github.com/NauticSensors/thingsboard" \
  -t $REG/tb-node:$VERSION msa/tb-node/target
docker buildx build --platform linux/amd64 --provenance=false --sbom=false --load \
  --label "org.opencontainers.image.revision=$REV" --label "org.opencontainers.image.version=$VERSION" \
  --label "org.opencontainers.image.source=https://github.com/NauticSensors/thingsboard" \
  -t $REG/tb-web-ui:$VERSION msa/web-ui/target
docker buildx build --platform linux/amd64 --provenance=false --sbom=false --load \
  --label "org.opencontainers.image.revision=$REV" --label "org.opencontainers.image.version=$VERSION" \
  --label "org.opencontainers.image.source=https://github.com/NauticSensors/thingsboard" \
  -t $REG/tb-http-transport:$VERSION msa/transport/http/target

# 3. Architectuur controleren: verwacht drie keer amd64
docker image inspect --format '{{.Architecture}}' $REG/tb-node:$VERSION $REG/tb-web-ui:$VERSION $REG/tb-http-transport:$VERSION
```

Mislukt een `RUN`-stap met `exec format error`, dan voert Docker op de Mac geen amd64-stappen uit. Bouw de images dan op een amd64-machine: kopieer de drie contexten (alleen wat het `Dockerfile` gebruikt) en gebruik daar dezelfde commando's.

De images hebben hiermee de registry-tag al. De `docker tag`-regels hieronder vervallen dan; alleen de push blijft over.

### Docker images taggen en pushen

```bash
VERSION=4.3.1.9  # pas aan naar de doelversie

docker tag thingsboard/tb-node:$VERSION registry.local.nauticsensors.com/bluestar/tb-node:$VERSION
docker tag thingsboard/tb-web-ui:$VERSION registry.local.nauticsensors.com/bluestar/tb-web-ui:$VERSION
docker tag thingsboard/tb-http-transport:$VERSION registry.local.nauticsensors.com/bluestar/tb-http-transport:$VERSION

docker push registry.local.nauticsensors.com/bluestar/tb-node:$VERSION
docker push registry.local.nauticsensors.com/bluestar/tb-web-ui:$VERSION
docker push registry.local.nauticsensors.com/bluestar/tb-http-transport:$VERSION
```

- Controleer vóór de push dat de tag nog niet bestaat: `docker manifest inspect <image>:$VERSION` hoort `no such manifest` te geven. Overschrijf een bestaande tag niet.
- Breekt de push van een grote laag af met `504 Gateway Timeout`, herhaal dan de push. De andere lagen staan er dan al.
- Controleer na de push dat de digest in de registry gelijk is aan het lokale image-ID.

## Stap 3 — Database backup

**Altijd** een database backup maken vóór de eerste DB-migratie.

PostgreSQL draait extern (niet in k8s) op `192.168.1.241`. Het cluster-runbook maakt daarnaast een pgbackrest-backup voor point-in-time-herstel.

Zet geen wachtwoorden in dit document: deze repository is publiek.

```bash
# Logische dump als gebruiker postgres op de database-VM; daar is geen wachtwoord voor nodig
ssh simon@192.168.1.241 'sudo -u postgres pg_dump -Fc -Z6 -d thingsboard_370' > thingsboard_370-pre-upgrade-$(date +%Y%m%d_%H%M%S).pgdump
chmod 600 thingsboard_370-pre-upgrade-*.pgdump
```

## Stap 4 — Tussenliggende DB-migraties uitvoeren

> **Let op (november 2026):** deze stap geldt alleen voor cross-minor upgrades tot en met 4.3. Bij een patch-upgrade sla je hem over (zie [Patch-upgrade binnen dezelfde minor](#patch-upgrade-binnen-dezelfde-minor)). Voor 4.3 → 4.4 werkt het anders: een aparte upgrade-pod, een licentiesleutel en een datamigratie naar het PE-model. Zie sectie 7 van het cluster-runbook. Deploy bij voorkeur met `-f values.yaml` in plaats van `--reuse-values` (zie [Bekende valkuilen na upgrade](#bekende-valkuilen-na-upgrade)).

Voor elke tussenliggende versie in het upgrade-pad (zie stap 1) voer je een DB-migratie uit met het **officiële ThingsBoard Docker image**. Dit hoeft niet met onze custom fork — het gaat alleen om het uitvoeren van de database schema-migraties.

### Hoe DB-migraties werken in het cluster

De TB-core StatefulSet in `homelab-infra` heeft twee relevante environment variables:

```yaml
# templates/node/msa/core-statefulset.yml
- name: UPGRADE_TB
  value: "true"       # zet op "true" om migratie te triggeren
- name: FROM_VERSION
  value: "4.2.0"      # de versie waar je VANDAAN upgradet
```

Wanneer een tb-core pod start met `UPGRADE_TB=true`:
1. **Eén pod** pakt de migratie-lock en voert de DB-migraties uit
2. Na succesvolle migratie **stopt deze pod** (exit 0) — dit is verwacht gedrag
3. Kubernetes herstart de pod, maar de migratie is al uitgevoerd
4. **Bij herstart met `UPGRADE_TB=true`** terwijl de migratie al gedraaid heeft, kan de pod in een error/restart loop komen — **dit is verwacht**. Ga direct door naar de volgende stap om `UPGRADE_TB` weer op `false` te zetten

### Per tussenliggende versie

Herhaal voor elke tussenliggende versie (bijv. 4.3.1):

#### 4a. Helm values aanpassen voor migratie

In `homelab-infra/apps/helm/thingsboard/thingsboard-cluster/`:

**`values.yaml`** — image tijdelijk naar officiële ThingsBoard:

```yaml
node:
  image:
    repository: thingsboard/tb-node
    tag: "4.3.1"
```

**`templates/node/msa/core-statefulset.yml`** — upgrade flags:

```yaml
- name: UPGRADE_TB
  value: "true"
- name: FROM_VERSION
  value: "4.3.0"   # de vorige versie
```

#### 4b. Deployen

```bash
cd homelab-infra/apps/helm/thingsboard/thingsboard-cluster
helm upgrade thingsboard . -n bluestar \
  --set node.image.repository=thingsboard/tb-node \
  --set node.image.tag=4.3.1 \
  --set engine.image.repository=thingsboard/tb-node \
  --set engine.image.tag=4.3.1 \
  --set web.image.repository=thingsboard/tb-web-ui \
  --set web.image.tag=4.3.1 \
  --set global.tag=4.3.1 \
  --reuse-values
```

> **⚠ Drift-waarschuwing**: `--set` overrides leven alleen in de helm release-state, **niet in `values.yaml`**. Werk `values.yaml` in git altijd direct bij naar dezelfde tags. Zonder dat rolt een latere `helm upgrade` (zonder `--set`) de tussenversie terug. Zie [Bekende valkuilen na upgrade](#bekende-valkuilen-na-upgrade).

#### 4c. Migratie volgen

```bash
# Volg de logs van de core pod
kubectl logs -n bluestar -l app=thingsboard-core --tail=200 -f
```

Wacht tot je ziet dat de migratie succesvol is afgerond. De pod zal daarna stoppen (exit 0). Dit is verwacht.

#### 4d. Upgrade flags resetten

Na succesvolle migratie **direct** `UPGRADE_TB` weer op `false` zetten om de restart-loop te stoppen:

```yaml
- name: UPGRADE_TB
  value: "false"
```

Opnieuw deployen:

```bash
helm upgrade thingsboard . -n bluestar --reuse-values
```

Wacht tot de pods stabiel draaien voordat je doorgaat naar de volgende versie.

## Stap 5 — Finale versie deployen (custom fork)

Nu alle tussenliggende migraties zijn uitgevoerd, deploy de custom fork als laatste stap.

### Helm chart updaten

**`Chart.yaml`**:

```yaml
appVersion: 4.3.1.9  # volledige upstream-versie
```

`tb-http-transport` en `tb-js-executor` vallen zonder eigen `image.tag` terug op `appVersion`. Zet `appVersion` daarom op de volledige versie en geef beide ook een expliciete tag. Alleen `tb-js-executor` is nog een upstream-image; controleer vooraf dat upstream de tag heeft gepubliceerd, bijvoorbeeld met `docker manifest inspect thingsboard/tb-js-executor:4.3.1.9`.

**`values.yaml`** — image naar onze custom fork. Werk **alle zes** tag-locaties bij in dezelfde commit (zie [Bekende valkuilen na upgrade](#bekende-valkuilen-na-upgrade)):

```yaml
global:
  tag: "4.3.1.9"

node:
  image:
    repository: registry.local.nauticsensors.com/bluestar/tb-node
    tag: "4.3.1.9-bluestar.1"

engine:
  image:
    repository: registry.local.nauticsensors.com/bluestar/tb-node
    tag: "4.3.1.9-bluestar.1"

web:
  image:
    repository: registry.local.nauticsensors.com/bluestar/tb-web-ui
    tag: "4.3.1.9-bluestar.1"
  # tb-web-ui is een Node.js proces met liveness probe op /index.html (timeout 10s, hardcoded
  # in de chart). Met de chart-default 100m/100Mi blokkeert de event loop bij piek-load → probe
  # timeout → restart-loop → cloudflared krijgt "context canceled" → bezoekers zien een
  # Cloudflare error pagina. Onderstaande resources zijn geverifieerd voldoende voor productie.
  resources:
    limits:
      cpu: "500m"
      memory: 256Mi
    requests:
      cpu: "200m"
      memory: 128Mi

js:
  image:
    tag: "4.3.1.9"   # upstream thingsboard/tb-js-executor

transports:
  http:
    imagePullSecret: registry-local-nauticsensors
    image:
      repository: registry.local.nauticsensors.com/bluestar/tb-http-transport
      tag: "4.3.1.9-bluestar.1"
```

**`templates/node/msa/core-statefulset.yml`** — upgrade flags, **alleen bij een cross-minor upgrade**. Bij een patch-upgrade blijft `UPGRADE_TB` op `"false"` staan en sla je dit over:

```yaml
- name: UPGRADE_TB
  value: "true"
- name: FROM_VERSION
  value: "4.3.1"   # de vorige tussenversie
```

### Deployen

Bij voorkeur **zonder `--set`**, vanuit de bijgewerkte `values.yaml` in `homelab-infra/apps/helm/thingsboard/`:

```bash
cd homelab-infra/apps/helm/thingsboard
helm upgrade thingsboard ./thingsboard-cluster -n bluestar -f values.yaml
```

Verifieer eerst de diff (vereist plugin `helm-diff`):

```bash
helm diff upgrade thingsboard ./thingsboard-cluster -n bluestar -f values.yaml
```

Alleen wanneer je écht een tijdelijke override nodig hebt (bijv. een testbuild) gebruik je `--set` — onthoud dan dat je `values.yaml` daarna alsnog moet bijwerken om drift te voorkomen.

### Migratie volgen en afronden

Dit is alleen nodig bij **cross-minor upgrades** (bijv. 4.2.x → 4.3.x). Bij patch releases binnen dezelfde minor is geen migratie nodig en kun je deze stap overslaan.

Bij cross-minor upgrades, zelfde procedure als stap 4c/4d:
1. Volg logs, wacht op succesvolle migratie
2. Pod stopt na migratie (verwacht)
3. Zet `UPGRADE_TB` terug naar `false`
4. Deploy opnieuw
5. Wacht tot alle pods stabiel draaien

## Stap 6 — Verificatie

1. Controleer of de UI bereikbaar is en de juiste versie toont
2. Test alarm flow (de custom `${ss:...}` substitutie) met een test-device
3. Controleer logs op errors:
   ```bash
   kubectl logs -n bluestar -l app=thingsboard-core --tail=100
   ```

## Stap 7 — Afronden

```bash
cd thingsboard

# Leg de gedeployde commit vast met een tag (conventie: bluestar-v<versie>)
git tag -a bluestar-v4.3.1.8 -m "NauticSensors fork: upstream 4.3.1.8 + BlueStar customizations"

# Push de gerebaste fork-branch naar origin. Vul bij de lease de commit in
# waar origin/bluestar-4.3 op stond toen je de rebase begon.
git push origin bluestar-4.3 --force-with-lease=bluestar-4.3:<oude commit>
git push origin bluestar-v4.3.1.8

# Bij een minor/major upgrade: push de nieuwe branch
git push origin bluestar-4.4 -u
```

De push herschrijft `bluestar-4.3`, omdat de branch gerebased is. De lease met de oude commit voorkomt dat tussentijds werk van een ander ongemerkt wordt overschreven. De vorige stand blijft bereikbaar via de vorige tag, bijvoorbeeld `bluestar-v4.3.1.2`.

Commit de Helm chart wijzigingen in `homelab-infra`.

## Checklist

### Voorbereiding
- [ ] Upstream remote geconfigureerd
- [ ] `git fetch upstream --tags`
- [ ] Release notes gelezen voor alle tussenliggende versies
- [ ] Upgrade-pad vastgelegd (alle tussenversies geïdentificeerd)
- [ ] Gecontroleerd of upstream onze customizations heeft overgenomen

### Custom fork bouwen
- [ ] Rebase op nieuwe versie (conflicts opgelost)
- [ ] Custom patches nog intact (check `resolveAttributePatterns()` in AlarmState.java)
- [ ] Gebouwd met Maven; de images zijn `linux/amd64` (op een Apple Silicon-Mac via het buildx-recept)
- [ ] Docker images getagd en gepusht naar `registry.local.nauticsensors.com`

### Database
- [ ] Database backup gemaakt

### Tussenliggende migraties
- [ ] Per tussenversie: officieel TB image ingesteld
- [ ] Per tussenversie: `UPGRADE_TB=true` + juiste `FROM_VERSION`
- [ ] Per tussenversie: migratie succesvol afgerond in logs
- [ ] Per tussenversie: `UPGRADE_TB=false` teruggezet, pods stabiel

### Finale deployment
- [ ] Custom fork image ingesteld
- [ ] Alleen cross-minor: `UPGRADE_TB=true` + `FROM_VERSION` van laatste tussenversie (bij een patch-upgrade blijft `UPGRADE_TB` op `false`)
- [ ] Migratie succesvol afgerond (patch-upgrade: `System data patch update completed successfully` in het core-log)
- [ ] `UPGRADE_TB=false` teruggezet
- [ ] `Chart.yaml` appVersion en alle zes tags in `values.yaml` bijgewerkt
- [ ] **`values.yaml` in sync met live cluster** — zie [Bekende valkuilen na upgrade](#bekende-valkuilen-na-upgrade)
- [ ] UI bereikbaar + juiste versie
- [ ] Alarm flow getest
- [ ] Fork-branch en tag `bluestar-v<versie>` gepusht naar origin
- [ ] Helm chart wijzigingen gecommit in homelab-infra

## Bekende valkuilen na upgrade

Verzameld uit een eerdere upgrade-cyclus die deze tekortkomingen aan het licht bracht.

### 1. Drift tussen `values.yaml` en helm release-state

`helm upgrade --set ... --reuse-values` schrijft de overrides **niet terug naar `values.yaml`**. Ze leven alleen in de helm release secret. Gevolg: `values.yaml` blijft op de oude tags staan terwijl de cluster op de nieuwe versie draait. Een latere `helm upgrade -f values.yaml` (zonder `--set`) **rolt het cluster terug** naar de oude tags.

**Detecteer drift** na elke deployment:

```bash
# Toont de overrides zoals helm ze ziet
helm -n bluestar get values thingsboard

# Diff helm-render vs huidige cluster (vereist helm-diff plugin)
cd homelab-infra/apps/helm/thingsboard
helm diff upgrade thingsboard ./thingsboard-cluster -n bluestar -f values.yaml
```

Als die diff niet leeg is op `image:` regels: `values.yaml` is out-of-sync. Werk hem bij en commit voordat iemand anders een routine-upgrade draait.

**Voorkeursmethode**: deploy altijd via `-f values.yaml` (zonder `--set`). `--set` alleen voor echte tijdelijke overrides, en dan altijd de waarde direct erna ook in `values.yaml` zetten.

### 2. Tag-bronnen: `global.tag` en `appVersion`

Elke workload bepaalt zijn image-tag via fallback-logica in `thingsboard-cluster/templates/_helpers.tpl`. De bronnen verschillen per component:

| Component | Image | Tag-bron, in volgorde |
|---|---|---|
| `tb-core` (StatefulSet) | `registry.local.nauticsensors.com/bluestar/tb-node` | `node.image.tag`, anders `global.tag`, anders `appVersion` |
| `tb-rule-engine` (StatefulSet) | `registry.local.nauticsensors.com/bluestar/tb-node` | `engine.image.tag`, anders `global.tag`, anders `appVersion` |
| `tb-web-ui` (Deployment) | `registry.local.nauticsensors.com/bluestar/tb-web-ui` | `web.image.tag`, anders `global.tag`, anders `appVersion` |
| `tb-http-transport` (StatefulSet) | `registry.local.nauticsensors.com/bluestar/tb-http-transport` (tot en met 4.3.1.8 upstream) | `transports.http.image.tag`, anders `appVersion` |
| `tb-js-executor` (Deployment ×5) | `thingsboard/tb-js-executor` (upstream) | `js.image.tag`, anders `appVersion` |

`global.tag` raakt `tb-http-transport` en `tb-js-executor` dus niet. Zonder eigen tag volgen die `appVersion` uit `Chart.yaml`. Tot 4.3.1.8 stond `appVersion` op `4.3.1`. Daardoor bleven `tb-http-transport` en `tb-js-executor` op de ongepatchte `4.3.1` staan, terwijl de fork-images al op `4.3.1.2` zaten. Sinds 4.3.1.8 hebben beide een expliciete tag in `values.yaml` en staat `appVersion` op de volledige versie. Werk bij een upgrade alle zes de tags en `appVersion` bij.

### 3. `tb-web-ui` resource limits standaard te laag

De chart-default in `thingsboard-cluster/values.yaml` is **`100m CPU / 100Mi memory`** voor `web.resources` (zowel limit als request). Onder echte productie-load blokkeert de Node.js event loop kortstondig (GC, piek requests) → liveness probe op `/index.html` (timeout `10s`, hardcoded in [tb-web-ui-deployment.yml](../homelab-infra/apps/helm/thingsboard/thingsboard-cluster/templates/web/tb-web-ui-deployment.yml)) faalt → kubelet `SIGTERM` → pod restart.

Symptomen:
- `RESTARTS` op `thingsboard-web-ui` loopt op met `Reason: Completed` (exit 0, want SIGTERM is netjes opgevangen)
- Events: `Liveness probe failed: context deadline exceeded`
- In `cloudflared` logs: bursts van `Failed to proxy HTTP: Incoming request ended abruptly: context canceled` met `originService=https://traefik.traefik.svc.cluster.local:443`
- Bezoekers krijgen tijdens de ~10-30s downtime een Cloudflare error pagina

**Aanbevolen waarden** in `homelab-infra/apps/helm/thingsboard/values.yaml`:

```yaml
web:
  resources:
    limits:   { cpu: "500m", memory: 256Mi }
    requests: { cpu: "200m", memory: 128Mi }
```

Deze haalt de pod uit `Guaranteed` QoS (waar requests==limits) naar `Burstable`, wat hier gewenst is — we willen juist headroom geven voor pieken.

### 4. Liveness `timeoutSeconds: 10` is hardcoded

In [tb-web-ui-deployment.yml](../homelab-infra/apps/helm/thingsboard/thingsboard-cluster/templates/web/tb-web-ui-deployment.yml) staat de liveness probe niet onder `.Values` — `timeoutSeconds: 10` is letterlijk in het template. Als de resource-bump uit punt 3 niet voldoende blijkt, vergt aanpassen van de timeout een chart-template wijziging (niet alleen values).

### Hygiëne-stappen na elke upgrade

1. `helm -n bluestar get values thingsboard` — alle tags moeten matchen met `values.yaml` in git
2. `helm diff upgrade thingsboard ./thingsboard-cluster -n bluestar -f values.yaml` — moet leeg of alleen "no changes" zijn
3. `kubectl -n bluestar get pods -l app=thingsboard-web-ui` — restart-count moet 24u stabiel blijven na de upgrade
4. Commit de finale `values.yaml` in `homelab-infra` zodat de live state reproduceerbaar is
