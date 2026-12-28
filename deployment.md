# web-vm

Server voor **kapsalonkris.be** (WordPress) en **administratie.site** (site-admin, Spring Boot).  
Vervangt sinds 28/12/2026 de oude Amazon Linux 2-server (`i-089ca88e653f5eec3`).

## In een notendop

| Key            | Value                                                                                            |
| -------------- | ------------------------------------------------------------------------------------------------ |
| Instance       | `i-03f433de43611a7eb`, Name `web-vm`                                                             |
| Type           | t4g.small (ARM/Graviton, 2 vCPU, 2 GB RAM) + 2 GB swapbestand                                    |
| OS             | Amazon Linux 2023 (ondersteund tot 30/06/2029)                                                   |
| Regio / AZ     | eu-west-3 (Parijs) / eu-west-3c, default VPC `vpc-339b485a`, subnet `subnet-c4979f8e`            |
| Schijf         | 20 GB gp3, versleuteld, `web-vm-root`                                                            |
| Publiek IP     | Elastic IP `15.188.113.216` (`eipalloc-0804c18c03e97eed0`)                                       |
| SSH            | `ssh -i web-vm.pem ec2-user@15.188.113.216` (key pair `alledaaaaags`)                            | 
| Security group | `sg-00c4f3a3295e6f316` "web-vm": 80 en 443 publiek, 22 alleen vanaf `213.118.243.158/32` (thuis) |
| IAM-rol        | `web-vm` (instance profile `web-vm`)                                                             |
| Metadata       | IMDSv2 verplicht, hop limit 2 (nodig zodat containers de IAM-rol kunnen gebruiken)               |
| Kost           | ~$13,70/maand on-demand + ~$3,60 IPv4 + ~$1,90 schijf 🐶                                         |

### Domeinen

| Domein             | DNS (Route 53)     | Wat                                                     | 
| ------------------ | ------------------ | ------------------------------------------------------- |
| kapsalonkris.be    | A → 15.188.113.216 | WordPress (klant: kapsalon Kris)                        |
| administratie.site | A → 15.188.113.216 | site-admin: beheer van de Meulemeershoeve-site          |


## Architectuur

```  
internet ──► :80/:443  caddy ──┬─ kapsalonkris.be ──► wordpress (php-fpm :9000) ──► db (MariaDB)  
                               └─ administratie.site ──► site-admin (:8081) ──► AWS S3 (via IAM-rol)  
```  

Alles draait in Docker Compose (project `web`) in `/opt/web`:

| Service      | Image                    | Rol                                                                                       | 
| ------------ | ------------------------ | ----------------------------------------------------------------------------------------- |
| `caddy`      | `caddy:2`                | Reverse proxy, HTTPS met Let's Encrypt (automatisch aangevraagd en vernieuwd), http→https |
| `wordpress`  | `wordpress:6-php8.3-fpm` | PHP-FPM. De WordPress-bestanden staan op de host in `/opt/web/wordpress`                  |
| `db`         | `mariadb:11.4`           | Database `wordpress-db`, in het Docker-volume `web_db`                                    |
| `site-admin` | `eclipse-temurin:25-jre` | Draait `site-admin/app.jar` met `-Xmx512m`, als uid 1000                                  |

Alle containers hebben `restart: unless-stopped` en starten mee op na een reboot (de Docker-service is enabled).

### Bestanden op de server (`/opt/web`)

| Pad                                             | Inhoud                                                                                                     |
| ----------------------------------------------- | ---------------------------------------------------------------------------------------------------------- |
| `compose.yml`                                   | De Compose-definitie (kopie: `compose.yml` hier)                                                           |
| `.env`                                          | **Secret.** `WP_DB_USER`, `WP_DB_PASSWORD`, `DB_ROOT_PASSWORD` (chmod 600)                                 |
| `caddy/Caddyfile`                               | Sites en routing (kopie: `caddy/Caddyfile` hier)                                                           |
| `php/wordpress.ini`                             | PHP-limieten: upload 64M, memory 256M (kopie: `php/wordpress.ini` hier)                                    |
| `wordpress/`                                    | WordPress-installatie, eigenaar uid 33 (www-data in de container)                                          |
| `wp.sh`                                         | WP-CLI-helper (kopie: `wp.sh` hier)                                                                        |
| `db-init/wordpress.sql.gz`                      | Dump van de oude server (28/12/2026), wordt alleen gebruikt als het DB-volume leeg is                      |
| `site-admin/app.jar`                            | De site-admin-jar **zonder** secrets in `application.properties`                                           |
| `site-admin/.env`                               | **Secret.** OAuth-secrets Google/Microsoft, `GITHUB_TOKEN`                                                 | 
| `site-admin/data/`                              | Oude data van de phishingtests (`qrs.csv`, `userclicks.csv`), gemount op `/data`. Wordt niet meer gebruikt |
| `site-admin/site-admin-0.0.1-SNAPSHOT.jar.orig` | Originele jar, **bevat nog de oude secrets**. Verwijderen zodra de oude server weg is                      |
| `backup/`                                       | Back-ups van vóór de updates op 28/12/2026 (DB-dumps + tarballs)                                           |

## IAM-rol `web-vm`

Inline policy `web-vm-app`:

- S3: `ListBucket` op `be.meulemeershoeve`, `Get/Put/DeleteObject` op `be.meulemeershoeve/*`
- SES: `SendEmail`, `SendRawEmail` op `arn:aws:ses:eu-west-3:656611681176:identity/*`  
  (was voor de phishingtests via `vlaanderen.click`; site-admin gebruikt dit niet meer)

Krijgt site-admin een `AccessDenied` in de logs, dan gebruikt de app een bucket of identiteit die hier ontbreekt:  
voeg die toe aan de policy in plaats van brede rechten te geven.

## Dagelijks beheer

Alle commando's als `ec2-user` in `/opt/web`.

```bash  
cd /opt/web  
docker compose ps                         # status  
docker compose logs -f --tail 100 caddy   # logs (ook: wordpress, db, site-admin)  
docker compose restart site-admin         # één service herstarten  
docker compose up -d                      # na een wijziging aan compose.yml of een .env  
docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile   # na een wijziging aan de Caddyfile  
```  

### WordPress (WP-CLI)

```bash  
./wp.sh core version  
./wp.sh plugin list --update=available  
./wp.sh plugin update <slug>  
./wp.sh core update && ./wp.sh core update-db  
./wp.sh user update <login> --user_pass='<nieuw wachtwoord>'   # wachtwoord resetten (er is geen mail, zie hieronder)  
```  

Maak vóór updates een back-up (zie verder). De login-URL is verborgen door LoginPress "hide login":  
`/wp-admin` en `/wp-login.php` geven bewust een 404.

### Nieuwe versie van site-admin uitrollen

De broncode staat in `/home/franky/dev/site-admin`. Vereist lokaal: Java 25 en npm. De lokale `application.properties`  
bevat echte secrets, daarom bouw je in een schone kopie waarin ze leeggemaakt zijn. Op de server komen ze uit  
`site-admin/.env`. Voer alles uit in dezelfde terminal.

**1. Bouwen en testen** (bouwt de laatste commit, dus commit eerst je codewijzigingen)

```bash  
cd /home/franky/dev/site-admin  
BUILD=$(mktemp -d)  
git archive HEAD | tar x -C "$BUILD"  
sed -E -e 's/^([^#=]*(client-secret|github\.token)[^=]*)=.*/\1=/' \  
       -e 's/(CommonsRequestLoggingFilter)=DEBUG/\1=INFO/' \  
  src/main/resources/application.properties > "$BUILD/src/main/resources/application.properties"  
(cd "$BUILD" && SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENTSECRET=dummy \  
  SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_MICROSOFT_CLIENTSECRET=dummy GITHUB_TOKEN=dummy ./mvnw clean package)  
JAR="$BUILD/target/site-admin-0.0.1-SNAPSHOT.jar"  
unzip -p "$JAR" BOOT-INF/classes/application.properties | grep -E 'client-secret|github.token'   # moet leeg zijn na de =  
```  

Logging op `INFO`: met `DEBUG` komen formulierinhoud en login-codes in de serverlogs.

**2. Uploaden** (onder een andere naam: overschrijf nooit de jar van een draaiende app)

```bash  
KEY=/home/franky/dev/site-admin/web-vm.pem  
HOST=ec2-user@15.188.113.216  
scp -i "$KEY" "$JAR" "$HOST:/opt/web/site-admin/app.jar.new"  
```  

**3. Omschakelen** (administratie.site is ongeveer 10 seconden onbereikbaar)

```bash  
ssh -i "$KEY" "$HOST" 'cd /opt/web && cp -p site-admin/app.jar backup/app.jar.vorige \  
  && mv site-admin/app.jar.new site-admin/app.jar \  
  && docker compose up -d --no-deps --force-recreate site-admin'  
```  

**4. Controleren**, en daarna zelf inloggen op https://administratie.site

```bash  
curl -i https://administratie.site/actuator/health    # verwacht: 200  
ssh -i "$KEY" "$HOST" 'cd /opt/web && docker compose ps && docker compose logs --tail 50 site-admin'  
```  

**Terugdraaien**

```bash  
ssh -i "$KEY" "$HOST" 'cd /opt/web && cp -p backup/app.jar.vorige site-admin/app.jar.new \  
  && mv site-admin/app.jar.new site-admin/app.jar \  
  && docker compose up -d --no-deps --force-recreate site-admin'  
```  

**Nieuwe Java-versie?** `java.version` in `pom.xml` mag niet hoger zijn dan de versie van de image `eclipse-temurin:<versie>-jre`  
in `/opt/web/compose.yml`. Pas eerst de image aan (ook in de lokale kopie) en schakel dan pas om.  
Moet je terug naar de versie van vóór Java 25: zet `backup/app.jar.pre-java25` en `backup/compose.yml.pre-java25` samen terug.

Omgevingsvariabelen overschrijven properties volgens Spring Boot "relaxed binding", bv.  
`github.token` → `GITHUB_TOKEN`, `spring.security.oauth2.client.registration.google.client-secret` →  
`SPRING_SECURITY_OAUTH2_CLIENT_REGISTRATION_GOOGLE_CLIENTSECRET`.

### Secrets vervangen

Pas het juiste `.env`-bestand aan (`nano /opt/web/site-admin/.env`) en voer `docker compose up -d site-admin` uit.  
Het databasewachtwoord wijzigen vraagt meer: wijzig het in MariaDB, in `/opt/web/.env` **en** in `wordpress/wp-config.php`.

### Besturingssysteem bijwerken

```bash  
sudo dnf upgrade --releasever=latest -y && sudo reboot  
```  

Images bijwerken: `docker compose pull && docker compose up -d`, daarna `docker image prune -f`.

## Back-ups en herstel

- **Volledige server:** EBS-snapshots. *(Nog in te stellen: AWS Backup-plan, dagelijks, 14 dagen bewaren.)*
- **Handmatige back-up van WordPress:**

  ```bash  
  cd /opt/web  
  docker compose exec -T db sh -c 'mariadb-dump -uroot -p"$MARIADB_ROOT_PASSWORD" --single-transaction wordpress-db' | gzip > backup/wp-$(date +%F).sql.gz  
  sudo tar -czf backup/wp-files-$(date +%F).tgz -C wordpress .  
  ```  
- **Database terugzetten:**

  ```bash  
  zcat backup/<dump>.sql.gz | docker compose exec -T db sh -c 'mariadb -uroot -p"$MARIADB_ROOT_PASSWORD" wordpress-db'  
  ```  
## Mail

- **WordPress verstuurt geen mail.** Er is geen SMTP geconfigureerd. Op de oude server stond postfix, maar AWS  
  blokkeert uitgaande poort 25, dus er kwam toen ook niets aan. Gevolgen: geen meldingen van Wordfence of het  
  contactformulier, en geen "wachtwoord vergeten". Inzendingen van het contactformulier staan wel in de database  
  (plugin Contact Form CFDB7, te bekijken in wp-admin). Wil je mail terug: SES-identiteit voor kapsalonkris.be  
  (DKIM in Route 53) + een SMTP-plugin op poort 587.
- **site-admin** verstuurt geen mail meer (de phishingtests via SES zijn verwijderd op 28/12/2026).

## Beveiligingsmaatregelen

- Caddy blokkeert `/wp-content/uploads/*.php`, verborgen bestanden (`/.*`), `/wp-config.php` en `/info.php` (404).
- De database is niet bereikbaar van buitenaf (geen gepubliceerde poort).
- Wordfence en LoginPress (hide login, limit login attempts) zijn actief in WordPress.
- SSH alleen vanaf het thuis-IP. **Verandert dat IP?** Pas de regel aan in security group `sg-00c4f3a3295e6f316`  
  of gebruik SSM Session Manager.

## Geschiedenis

**28/12/2026: migratie vanaf de oude server**

- Oude server: `i-089ca88e653f5eec3` (Name "Alledaags", de vroegere naam van site-admin), t3a.micro, Amazon Linux 2 (geen updates meer sinds 30/06/2026), nginx +  
  PHP 8.2 + MariaDB 5.5 + Java 21 als systemd-service. Snapshot vóór de migratie: `snap-06a473a9dd4aa4509`.
- Data overgezet om ~13:24 UTC. Overgeschakeld om 13:47 UTC door het Elastic IP te verhangen. Er is bewust  
  geen tweede synchronisatie gedaan.
- WordPress bijgewerkt van 6.6.1 naar 7.2. Bijgewerkte plugins: Contact Form 7, Popup Maker, TablePress,  
  Duplicate Post, Yoast SEO, The Post Grid, Akismet en WordPress Importer. Back-ups van vóór de updates staan  
  in `backup/`.
- Secrets uit de jar van site-admin gehaald en in `site-admin/.env` gezet. `info.php` (phpinfo) niet meegenomen.
- Gekozen voor één aparte VM voor deze twee apps, los van SecurityPro: zo delen ze geen IAM-rol, geen IP-adres  
  en geen geheugen met de scanner (zie `docs/plans/02-aws-architecture.md` in de securitypro.be-repo).
- Service, container en map hernoemd van `alledaags` naar `site-admin`. De vorige `compose.yml` en `Caddyfile` staan  
  in `backup/` (`*.pre-site-admin`).
- site-admin bijgewerkt naar Java 25 en Spring Boot 4 (commit `e290ae6`), zonder de phishingtests. De vorige versie staat  
  in `backup/` (`app.jar.pre-java25`, `compose.yml.pre-java25`).

## Openstaande punten

- [ ] Resten van de phishingtests opruimen: de SES-rechten in `web-vm-app`, `APPLICATION_USER_FILE_LOCATION` in  
  `site-admin/.env` en de CSV-bestanden in `site-admin/data/`. De map zelf is nog de `working_dir` in `compose.yml`.
- [ ] De oude server stoppen, en na ~2 weken (rond 11/01/2027) verwijderen, samen met: IAM-rol  
  `Ec2_readS3_goNutsOnDynamoDB` (S3/SES FullAccess!), security groups "Healthcheck" en "launch-wizard-1",  
  en `site-admin/site-admin-0.0.1-SNAPSHOT.jar.orig`.
- [ ] AWS Backup-plan voor web-vm (dagelijks, 14 dagen).
- [ ] Pro-plugins bijwerken (licentie nodig): **Master Slider Pro 3.6.5 (kwetsbaar)**, WPBakery 6.7.0,  
  Neve Pro Addon 2.8.6, The Post Grid Pro 6.0.2, LoginPress Pro 2.5.3. Daarna het thema Neve 3.5.1 → 4.x.
- [ ] Rond half januari 2027: een Reserved Instance overwegen als t4g.small de juiste maat blijkt.  
  Prijzen eu-west-3: Standard 1 jaar, niets vooraf ≈ $8,69/maand (−37%); 3 jaar ≈ $5,91/maand.
- [ ] HSTS-header voor administratie.site opnieuw instellen indien gewenst (nginx stuurde die, Caddy standaard niet).