# SendMail

Librería modular de correo SMTP para Java y Spring Boot. Incluye cuerpos de texto y HTML, adjuntos locales o remotos, envío asíncrono y lotes con concurrencia limitada.

## Compatibilidad

| Módulo | Java mínimo | Uso |
| --- | --- | --- |
| `sendmail-core` | 8 | API independiente de JavaMail y Spring |
| `sendmail-smtp-javax` | 8 | Transporte con paquetes `javax.mail` |
| `sendmail-smtp-jakarta` | 17 | Transporte con paquetes `jakarta.mail` y Eclipse Angus |
| `sendmail-remote-fs` | 8 | Integración con la API de conexiones y sesiones de remote-fs |
| `sendmail-spring-boot2-starter` | 8 | Boot 2.7; compatibilidad heredada |
| `sendmail-spring-boot3-starter` | 17 | Boot 3.5; compatibilidad heredada |
| `sendmail-spring-boot4-starter` | 17 | Boot 4.1 |
| `sendmail-demo` | 8 | Ejemplos contra un servidor SMTP local |

Selecciona **un transporte SMTP y, si usas Spring, un starter**. Los adaptadores SMTP comparten `es.construk.sendmail.smtp.SmtpMailTransport`; combinar ambos JAR introduce clases duplicadas. Los starters también son mutuamente excluyentes.

Los artefactos están destinados al classpath. Aunque declaran nombres de módulo automáticos estables, core y el transporte comparten el paquete `smtp`; no se ofrece todavía una distribución JPMS completa para el module-path.

Las pruebas utilizan Boot 2.7.18 con Spring 5.3.39, Boot 3.5.16 y Boot 4.1.1. La aplicación consumidora debe gestionar Spring mediante su BOM: las dependencias de autoconfiguración son opcionales. Consulta los riesgos conocidos de las líneas 2 y 3 en [SECURITY.md](SECURITY.md).

## Dependencias

Versión de esta entrega: `0.1.0`. Para Java 8 añade:

```xml
<dependency>
  <groupId>es.construk.sendmail</groupId>
  <artifactId>sendmail-smtp-javax</artifactId>
  <version>0.1.0</version>
</dependency>
```

El transporte incluye `sendmail-core` transitivamente. Para Java 17+ sustituye el artifactId por `sendmail-smtp-jakarta`. Para una aplicación Spring Boot 4 añade su starter:

```xml
<dependency>
  <groupId>es.construk.sendmail</groupId>
  <artifactId>sendmail-spring-boot4-starter</artifactId>
  <version>0.1.0</version>
</dependency>
```

La publicación se realiza en Maven Central mediante el flujo firmado descrito en [releases](docs/releases.md). Los starters Boot 2/3 se conservan en el código fuente, pero quedan fuera de esta distribución por sus vulnerabilidades upstream conocidas.

Si usas varios módulos, importa `sendmail-bom` para alinear sus versiones; después puedes omitir `<version>` en las dependencias SendMail. Este BOM no sustituye la gestión de Spring Boot de tu aplicación.

```xml
<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>es.construk.sendmail</groupId>
      <artifactId>sendmail-bom</artifactId>
      <version>0.1.0</version>
      <type>pom</type>
      <scope>import</scope>
    </dependency>
  </dependencies>
</dependencyManagement>
```

## Uso básico

```java
import es.construk.sendmail.*;
import es.construk.sendmail.body.HtmlBody;
import es.construk.sendmail.smtp.*;

SmtpConfig config = SmtpConfig.builder()
    .host("smtp.example.com")
    .port(587)
    .auth(true)
    .username(System.getenv("SMTP_USERNAME"))
    .password(System.getenv("SMTP_PASSWORD"))
    .tlsMode(TlsMode.STARTTLS)
    .defaultFrom("no-reply@example.com")
    .build();

try (EmailClient client = new DefaultEmailClient(new SmtpMailTransport(config))) {
    EmailRequest request = EmailRequest.builder()
        .to("recipient@example.com")
        .subject("Informe de España")
        .body(new HtmlBody("<h1>Informe</h1>"))
        .build();

    EmailResult result = client.send(request);
    if (!result.isSuccess()) {
        throw new EmailException(result.getErrorMessage(), result.getCause());
    }
    // El servidor SMTP ha aceptado el mensaje; revisar también getCleanupErrors().
}
```

`isSuccess()` indica aceptación SMTP, no entrega final ni lectura. `getMessageId()`, `getStatusCode()` y `getServerResponse()` permiten correlacionar el envío. `getCause()` conserva el fallo original; `getCleanupErrors()` informa de problemas de cierre sin cambiar un envío aceptado. No reenvíes un mensaje aceptado solo porque falle la limpieza.

Si se pierde la conexión durante DATA, el servidor puede haber aceptado el mensaje aunque el cliente no reciba la respuesta. La librería no reintenta automáticamente: una política de reintentos debe considerar posibles duplicados y entregas parciales.

## Configuración y validación

`SmtpConfig.Builder` admite host, puerto, credenciales, `auth`, `tlsMode`, remitente y Reply-To predeterminados, debug y propiedades JavaMail adicionales.

- Puerto válido: 1–65535. Los tres tiempos de espera deben ser positivos; por defecto son 10 000 ms.
- `auth(false)` prevalece aunque haya un username. El valor predeterminado es `true`, que exige username y password.
- `STARTTLS` es el valor predeterminado: exige TLS y falla si el servidor no lo ofrece. `SSL` cifra desde el inicio. Declara `NONE` explícitamente para SMTP local sin cifrado.
- AUTH sin TLS se rechaza salvo aceptación explícita mediante `allowInsecureAuthentication(true)`. En Spring corresponde a `allow-insecure-authentication`; úsalo solo en un sandbox aislado.
- Se comprueba la identidad del servidor y se utilizan el almacén de confianza y los protocolos de la JVM. En producción configura TLS y certificados válidos.
- Los campos tipados prevalecen sobre propiedades equivalentes de host, puerto, autenticación, TLS y tiempos de espera. Otras propiedades se conservan, por ejemplo `mail.smtp.ssl.protocols`.
- Las direcciones se validan antes del envío. Se rechaza CR/LF/NUL en cabeceras y metadatos y no se permite sobrescribir cabeceras estructurales mediante `header()`.

`EmailRequest` permite `from`, `replyTo`, `to`, `cc`, `bcc`, `subject`, `body`, adjuntos, cabeceras adicionales, tracking y solicitud de acuse de lectura. Debe existir al menos un destinatario, también puede ser únicamente CC o BCC.

Los cuerpos son `PlainTextBody`, `HtmlBody` y `AlternativeBody`. Un cuerpo ausente o un texto nulo se convierte en texto vacío. La solicitud de lectura depende del cliente del destinatario. El tracking está desactivado por defecto y requiere una URL HTTP(S); sus parámetros se codifican y el atributo HTML se escapa. Gestiona el consentimiento y la retención de datos en tu aplicación.

## Adjuntos y propiedad de recursos

```java
import es.construk.sendmail.attachment.AttachmentSources;

// Dentro del builder de EmailRequest:
.attachment(AttachmentSources.fromFile(new java.io.File("informe.pdf")))
.attachment(AttachmentSources.fromBytes(bytes, "datos.bin", "application/octet-stream"))
```

Cada `AttachmentSource.openStream()` debe proporcionar un flujo nuevo y reproducible: JavaMail puede abrirlo varias veces. Los arrays se copian al construir la fuente y los archivos locales originales se conservan. Una fuente basada en supplier debe crear un flujo nuevo en cada llamada.

El transporte cierra cada fuente una vez por identidad al terminar, también cuando el envío falla. Una fuente remota pertenece a **una operación de envío**: descarga una instantánea temporal, permite varias lecturas durante ese envío y elimina el temporal al cerrar. Crea otra fuente para cada envío o reintento; no compartas una fuente remota entre peticiones de un lote.

### remote-fs

Añade `sendmail-remote-fs` y el proveedor de remote-fs que necesites (SMB, SFTP, S3…). El adaptador depende únicamente de `remote-fs-api:0.1.0`, disponible en Maven Central; no fuerza proveedores ajenos a tu aplicación.

```java
import es.construk.fs.RemoteFsClient;
import es.construk.sendmail.remotefs.RemoteAttachmentSource;

// fs es un RemoteFsClient configurado con un proveedor y una conexión predeterminada.
RemoteAttachmentSource attachment = new RemoteAttachmentSource(
    fs, "/ruta/absoluta/informe.pdf", "application/pdf");
```

También existe `new RemoteAttachmentSource(path, remoteConnection, mimeType)` para una `RemoteConnection` explícita. El adaptador abre y cierra una sesión de descarga y conserva el cliente proporcionado por el consumidor. Una descarga fallida, omitida o incompleta nunca se adjunta como archivo vacío. Consulta [la migración](docs/migration.md) desde la antigua API `Credentials`.

## Asincronía y lotes

`sendAsync(request)` devuelve `CompletionStage<EmailResult>`. El cliente predeterminado dispone de hasta ocho hilos y una cola de 256 tareas para trabajo SMTP bloqueante. Al saturarse o cerrar el executor, la etapa termina excepcionalmente con `RejectedExecutionException`. El executor externo pasado al constructor pertenece al consumidor.

`close()` inicia el cierre del executor interno; las tareas ya aceptadas continúan. Espera las etapas pendientes cuando necesites asegurar su finalización antes de terminar el proceso. El transporte síncrono no posee un executor.

```java
List<EmailResult> results = client.sendBatch(requests,
    BatchOptions.builder().parallelism(4).failFast(true).build());
```

El lote devuelve un resultado por petición, en el orden de entrada, y valida todas las peticiones antes de empezar. La ventana de envíos pendientes está limitada por `parallelism`, con un máximo de 64; un valor superior se rechaza. Con `failFast`, un fallo impide programar nuevos envíos; los que ya están en curso conservan su resultado real.

Una interrupción previa impide iniciar envíos. Durante el lote se cancelan las tareas pendientes, se conserva el indicador de interrupción y se diferencia `BATCH_INTERRUPTED` de `BATCH_ABORTED`. Cancelar una tarea no revoca un mensaje que el servidor ya haya recibido.

## Spring Boot

El starter correspondiente incorpora el transporte adecuado y registra propiedades, `SmtpConfig`, `MailTransport` y `EmailClient`. La aplicación debe incorporar Spring Boot y su gestión de dependencias.

```yaml
sendmail:
  smtp:
    host: ${SMTP_HOST}
    port: 587
    auth: true
    username: ${SMTP_USERNAME}
    password: ${SMTP_PASSWORD}
    tls-mode: STARTTLS
    default-from: no-reply@example.com
    connection-timeout-ms: 10000
    read-timeout-ms: 10000
    write-timeout-ms: 10000
    debug: false
```

Puedes registrar un `SmtpConfigProvider` para cargar la configuración desde un gestor de secretos. Un bean propio de `SmtpConfig`, `MailTransport` o `EmailClient` tiene prioridad sobre el valor automático. Si proporcionas tu propio transporte o cliente no se exige configuración SMTP innecesaria. Spring cierra el cliente automático al destruir el contexto.

## Desarrollo y pruebas

Usa el Maven Wrapper incluido: fija Maven 3.9.16 y comprueba el SHA-256 de su descarga. En Windows ejecuta `mvnw.cmd`; en Linux/macOS, `./mvnw`. Requiere el JDK de la línea que quieras compilar. La integración requiere Docker CLI y un daemon disponible. El perfil `java17` se activa con JDK 17+ y añade Jakarta y Boot 4. Con JDK 8 el reactor contiene parent, BOM, core, javax, remote-fs y demo.

La API estable de remote-fs se resuelve desde Maven Central, sin credenciales ni un checkout adicional. Spring Boot 2 y 3 se conservan en perfiles explícitos por sus riesgos upstream:

```bash
# Compilación principal:
./mvnw -ntp clean verify
# Compatibilidad Java 8 / Boot 2:
./mvnw -ntp clean verify -Pspring-boot2
# Todos los módulos, con JDK 17+:
./mvnw -ntp clean verify "-Pspring-boot2,spring-boot3"
```

`verify` ejecuta pruebas, genera informes JaCoCo y exige al menos 90 % de líneas y ramas por módulo de librería. Animal Sniffer comprueba las llamadas a API Java 8, incluso al construir con un JDK superior. Se generan JAR, fuentes, Javadoc y POM con la versión resuelta.

```bash
# Docker disponible: pruebas reales SMTP, STARTTLS y consulta de la bandeja.
./mvnw -ntp clean verify -Pintegration
# Inventario de dependencias:
./mvnw -ntp package -Psbom -DskipTests
# Auditoría de dependencias; NVD_API_KEY es recomendable para actualizar NVD.
./mvnw -ntp "-Psbom,dependency-audit" -DskipTests package dependency-check:aggregate
```

La integración solicitada falla si Docker no está disponible; no se considera validada mediante pruebas omitidas. El SBOM CycloneDX queda en `target/bom.json` y `target/bom.xml`; los informes de seguridad, en `target/dependency-check-report.*`. La auditoría falla ante errores de actualización y CVSS ≥ 7. Para auditar también Spring heredado añade `spring-boot2,spring-boot3` a los perfiles: esa auditoría mantiene los hallazgos documentados en [SECURITY.md](SECURITY.md).

GitHub Actions comprueba Linux/Windows con JDK 8/17/21, compatibilidad de los starters, integración Docker, cobertura, secretos en fuentes e historial completo, auditoría y los artefactos de distribución. El control `verified` exige que todos terminen correctamente. La auditoría se repite semanalmente y reutiliza la base NVD entre ejecuciones. La primera carga usa los ficheros oficiales de NVD; después se exige una actualización por API antes del análisis. El secreto de repositorio `NVD_API_KEY` acelera esas actualizaciones. Se utilizan acciones e imágenes fijadas por SHA. La publicación manual exige este CI aprobado para el mismo commit, firma los artefactos y crea el tag tras confirmar la publicación.

Las integraciones crean y eliminan un Mailpit temporal mediante Docker CLI. Por defecto usan `localhost` y publican puertos en loopback. Para un daemon remoto o pruebas desde un contenedor, configura Docker CLI y `SENDMAIL_TEST_DOCKER_HOST` con el host accesible de sus puertos publicados. En ese caso los puertos temporales se publican en las interfaces del daemon.

### SMTP local y demo

```bash
docker compose -f docker-compose.smtp.yml up -d
./mvnw -ntp -pl sendmail-demo -am install -DskipTests
./mvnw -ntp -pl sendmail-demo exec:java
docker compose -f docker-compose.smtp.yml down
```

Mailpit escucha en `127.0.0.1:1025` y su bandeja está en [localhost:8025](http://localhost:8025). La demo no requiere crear un archivo: usa valores locales por defecto. Puedes copiar `.env.example` a `.env`; las variables del proceso prevalecen sobre el archivo. `SENDMAIL_DEMO_MODE=all` ejecuta los seis ejemplos. Usa `SENDMAIL_SMTP_TLS_MODE=STARTTLS` y credenciales externas para un servidor real. La demo termina con error si falla un envío y elimina sus temporales.

## Mantenimiento y distribución

Consulta [CHANGELOG.md](CHANGELOG.md), [la guía de contribución](CONTRIBUTING.md), [la migración](docs/migration.md), [las comprobaciones de calidad](docs/quality.md) y [las releases](docs/releases.md).

Antes de distribuir una versión, ejecuta las comprobaciones en los JDK soportados, revisa el SBOM y los avisos de seguridad y sigue el procedimiento de releases. Los artefactos publicados son inmutables: una corrección requiere una nueva versión.

Licencia [Apache 2.0](LICENSE). Los JAR binarios, de fuentes y de Javadoc incluyen LICENSE y NOTICE en `META-INF`.
