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

Las pruebas utilizan Boot 2.7.18 con Spring 5.3.39, Boot 3.5.16 y Boot 4.1.2. La aplicación consumidora debe gestionar Spring mediante su BOM: las dependencias de autoconfiguración son opcionales. Consulta los riesgos conocidos de las líneas 2 y 3 en [SECURITY.md](SECURITY.md).

## Dependencias

Versión de esta entrega: `0.2.2`. Para Java 8 añade:

```xml
<dependency>
  <groupId>es.construk.sendmail</groupId>
  <artifactId>sendmail-smtp-javax</artifactId>
  <version>0.2.2</version>
</dependency>
```

El transporte incluye `sendmail-core` transitivamente. Para Java 17+ sustituye el artifactId por `sendmail-smtp-jakarta`. Para una aplicación Spring Boot 4 añade su starter:

```xml
<dependency>
  <groupId>es.construk.sendmail</groupId>
  <artifactId>sendmail-spring-boot4-starter</artifactId>
  <version>0.2.2</version>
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
      <version>0.2.2</version>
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
    // El servidor SMTP ha aceptado el mensaje.
}
```

`isSuccess()` indica aceptación SMTP, no entrega final ni lectura. `getMessageId()`, `getStatusCode()` y `getServerResponse()` permiten correlacionar el envío. `getCause()` conserva el fallo original.

### Reintentos

El cliente reintenta por defecto (`RetryPolicy.defaults()`): hasta 3 intentos por petición, esperando unos 1 s y después unos 2 s. Cada espera varía hasta un 20 % (`jitter`) para que varios clientes no reintenten a la vez. En el peor caso un fallo transitorio añade unos 3 s antes de devolver el error. Para cambiarlo:

```java
EmailClient client = DefaultEmailClient.builder(new SmtpMailTransport(config))
    .retryPolicy(RetryPolicy.builder()
        .maxAttempts(5)            // incluye el primer intento; máximo 10
        .initialBackoffMs(500)     // 0,5 s, 1 s, 2 s... hasta maxBackoffMs (30 s)
        .jitter(0.1)               // variación de cada espera; 0 la hace exacta
        .build())
    .build();

// Sin reintentos:
DefaultEmailClient.builder(transport).retryPolicy(RetryPolicy.none()).build();
```

La condición predeterminada (`RetryPolicy.isTransientFailure`) solo reintenta fallos en los que el servidor seguro que no aceptó el mensaje: respuestas SMTP 4xx (421, 450, 451, 452…) y conexiones rechazadas. Los rechazos 5xx no se reintentan. Si se pierde la conexión durante DATA, el servidor puede haber aceptado el mensaje aunque el cliente no reciba la respuesta; por eso los timeouts de lectura no se reintentan. `retryOn(...)` sustituye la condición, asumiendo el riesgo de duplicados. Interrumpir el hilo detiene la espera y devuelve el último resultado.

En `sendAsync` cada intento se ejecuta en el executor, pero la espera entre intentos la gestiona un temporizador interno: una petición que espera su reintento no ocupa ningún hilo del pool. Cancelar el `CompletableFuture` o cerrar el cliente detiene los reintentos pendientes; al cerrar, esas peticiones terminan con su último resultado. En `send` y en los lotes la espera ocurre en el hilo que envía.

### Corte tras fallos seguidos

Si el servidor SMTP cae, el cliente deja de llamarlo durante un tiempo en lugar de acumular timeouts y reintentos (`CircuitBreakerPolicy.defaults()`). Tras 5 intentos seguidos que fallan por red o con una respuesta 4xx, el circuito se abre 30 s. Mientras está abierto, cada envío termina al momento con `getErrorMessage()` igual a `DefaultEmailClient.CIRCUIT_OPEN`, sin contactar con el servidor y sin reintentos. Pasado ese tiempo se deja pasar un intento de prueba: si funciona se vuelve a la normalidad; si falla, se abre otra vez. Cualquier respuesta que demuestre que el servidor está accesible (un envío correcto o un rechazo 5xx de un mensaje concreto) reinicia la cuenta. `isCircuitOpen()` sirve para un health check.

```java
DefaultEmailClient.builder(transport)
    .circuitBreaker(CircuitBreakerPolicy.builder()
        .failureThreshold(3)       // fallos seguidos que abren el circuito
        .openDurationMs(60000)     // tiempo abierto antes del intento de prueba
        .build())
    .build();

// Sin corte:
DefaultEmailClient.builder(transport).circuitBreaker(CircuitBreakerPolicy.disabled()).build();
```

## Configuración y validación

`SmtpConfig.Builder` admite host, puerto, credenciales, `auth`, `tlsMode`, remitente y Reply-To predeterminados, debug y propiedades JavaMail adicionales.

- Puerto válido: 1–65535. Los tres tiempos de espera deben ser positivos; por defecto son 10 000 ms.
- `maxMessagesPerConnection` (por defecto 100) limita cuántos mensajes envía una sesión por la misma conexión antes de reconectar; véase [lotes](#asincronía-y-lotes).
- `auth(false)` prevalece aunque haya un username. El valor predeterminado es `true`, que exige username y password.
- `STARTTLS` es el valor predeterminado: exige TLS y falla si el servidor no lo ofrece. `SSL` cifra desde el inicio. Declara `NONE` explícitamente para SMTP local sin cifrado.
- AUTH sin TLS se rechaza salvo aceptación explícita mediante `allowInsecureAuthentication(true)`. En Spring corresponde a `allow-insecure-authentication`; úsalo solo en un sandbox aislado.
- Se comprueba la identidad del servidor y se utilizan el almacén de confianza y los protocolos de la JVM. En producción configura TLS y certificados válidos.
- Los campos tipados prevalecen sobre propiedades equivalentes de host, puerto, autenticación, TLS y tiempos de espera. Otras propiedades se conservan, por ejemplo `mail.smtp.ssl.protocols`.
- Las direcciones se validan antes del envío. Se rechaza CR/LF/NUL en cabeceras y metadatos y no se permite sobrescribir cabeceras estructurales mediante `header()`.

`EmailRequest` permite `from`, `replyTo`, `to`, `cc`, `bcc`, `subject`, `body`, adjuntos, cabeceras adicionales, tracking y solicitud de acuse de lectura. `build()` exige al menos un destinatario, que puede ser únicamente CC o BCC, y lanza `EmailValidationException` en caso contrario. El formato de las direcciones lo valida el transporte al enviar.

Los cuerpos son `PlainTextBody`, `HtmlBody` y `AlternativeBody`. Un cuerpo ausente o un texto nulo se convierte en texto vacío. La solicitud de lectura depende del cliente del destinatario. El tracking está desactivado por defecto y requiere una URL HTTP(S); sus parámetros se codifican y el atributo HTML se escapa. Gestiona el consentimiento y la retención de datos en tu aplicación.

## Adjuntos y propiedad de recursos

```java
import es.construk.sendmail.attachment.AttachmentSources;

// Dentro del builder de EmailRequest:
.attachment(AttachmentSources.fromFile(new java.io.File("informe.pdf")))
.attachment(AttachmentSources.fromBytes(bytes, "datos.bin", "application/octet-stream"))
```

Cada `AttachmentSource.openStream()` debe proporcionar un flujo nuevo y reproducible: JavaMail puede abrirlo varias veces. Los arrays se copian al construir la fuente y los archivos locales originales se conservan. Una fuente basada en supplier debe crear un flujo nuevo en cada llamada.

El transporte **nunca cierra** las fuentes: pertenecen a quien las crea. Así una misma petición puede reintentarse o reenviarse y una fuente puede compartirse entre las peticiones de un lote. Las fuentes de archivo, bytes y supplier no retienen recursos. Una fuente remota descarga una sola vez una instantánea temporal, la reutiliza en todos los envíos y reintentos, y la elimina al cerrarla: ciérrala cuando ya no la necesite ningún envío, por ejemplo con try-with-resources alrededor del lote. Una fuente compartida por envíos concurrentes debe ser thread-safe; las incluidas lo son.

### remote-fs

Añade `sendmail-remote-fs` y el proveedor de remote-fs que necesites (SMB, SFTP, S3…). El adaptador depende únicamente de `remote-fs-api:0.1.0`, disponible en Maven Central; no fuerza proveedores ajenos a tu aplicación.

```java
import es.construk.fs.RemoteFsClient;
import es.construk.sendmail.remotefs.RemoteAttachmentSource;

// fs es un RemoteFsClient configurado con un proveedor y una conexión predeterminada.
try (RemoteAttachmentSource informe = new RemoteAttachmentSource(
        fs, "/ruta/absoluta/informe.pdf", "application/pdf")) {
    List<EmailRequest> requests = new ArrayList<>();
    for (String to : destinatarios) {
        requests.add(EmailRequest.builder().to(to).subject("Informe").attachment(informe).build());
    }
    client.sendBatch(requests, BatchOptions.defaults()); // una sola descarga
} // borra la instantánea temporal
```

También existe `new RemoteAttachmentSource(path, remoteConnection, mimeType)` para una `RemoteConnection` explícita. El adaptador abre y cierra una sesión de descarga y conserva el cliente proporcionado por el consumidor. Una descarga fallida, omitida o incompleta nunca se adjunta como archivo vacío. Consulta [la migración](docs/migration.md) desde la antigua API `Credentials`.

## Asincronía y lotes

`sendAsync(request)` devuelve `CompletionStage<EmailResult>`. El cliente predeterminado dispone de hasta ocho hilos y una cola de 256 tareas para trabajo SMTP bloqueante. Al saturarse o cerrar el executor, la etapa termina excepcionalmente con `RejectedExecutionException`. El executor externo pasado al constructor o a `builder(...).executor(...)` pertenece al consumidor y ejecuta tanto los envíos asíncronos como los workers de los lotes.

`close()` inicia el cierre del executor interno; las tareas ya aceptadas continúan. Espera las etapas pendientes cuando necesites asegurar su finalización antes de terminar el proceso. El transporte síncrono no posee un executor.

```java
List<EmailResult> results = client.sendBatch(requests,
    BatchOptions.builder().parallelism(4).failFast(true).build());
```

El lote devuelve un resultado por petición, en el orden de entrada, y valida todas las peticiones antes de empezar. Trabajan como máximo `parallelism` workers (hasta 64; un valor superior se rechaza), y el hilo que llama es uno de ellos. Cada worker abre una sesión del transporte (`MailTransport.openSession()`) y envía por **la misma conexión SMTP** todas las peticiones que toma: comprueba la conexión con NOOP antes de reutilizarla, reconecta tras un fallo y cada `maxMessagesPerConnection` mensajes. 1 000 correos con 4 workers abren unas 12 conexiones en vez de 1 000.

Sin executor propio, cada lote usa un pool temporal de hilos `sendmail-batch-N`. Con executor propio, los workers adicionales se ejecutan en él; como el hilo llamador también trabaja, el lote termina aunque esos workers no lleguen a arrancar (por ejemplo, si llamas a `sendBatch` desde un hilo de ese mismo executor saturado).

Con `failFast`, un fallo impide iniciar nuevos envíos; los que ya están en curso conservan su resultado real. Los reintentos de `RetryPolicy` se aplican a cada petición antes de considerarla fallida.

Una interrupción previa impide iniciar envíos. Durante el lote se cancelan las tareas pendientes, se conserva el indicador de interrupción y se diferencia `BATCH_INTERRUPTED` (envío en curso en otro worker) de `BATCH_ABORTED` (no iniciado); la petición que procesaba el hilo llamador conserva el resultado que devolvió el transporte. Cancelar una tarea no revoca un mensaje que el servidor ya haya recibido.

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
    max-messages-per-connection: 100
    debug: false
  retry:              # opcional; por defecto 3 intentos (max-attempts: 1 los desactiva)
    max-attempts: 3
    initial-backoff-ms: 1000
    max-backoff-ms: 30000
    multiplier: 2.0
    jitter: 0.2
  circuit-breaker:    # opcional; por defecto abre tras 5 fallos seguidos durante 30 s
    enabled: true
    failure-threshold: 5
    open-duration-ms: 30000
```

Puedes registrar un `SmtpConfigProvider` para cargar la configuración desde un gestor de secretos. Un bean propio de `SmtpConfig`, `MailTransport`, `RetryPolicy`, `CircuitBreakerPolicy` o `EmailClient` tiene prioridad sobre el valor automático. Si proporcionas tu propio transporte o cliente no se exige configuración SMTP innecesaria. Spring cierra el cliente automático al destruir el contexto.

## Desarrollo y pruebas

Usa el Maven Wrapper incluido: fija Maven 3.9.16 y comprueba el SHA-256 de su descarga. En Windows ejecuta `mvnw.cmd`; en Linux/macOS, `./mvnw`. Requiere el JDK de la línea que quieras compilar. La integración requiere Docker CLI y un daemon disponible. El perfil `java17` se activa con JDK 17+ y añade Jakarta y Boot 4. Con JDK 8 el reactor contiene parent, BOM, core, javax, remote-fs y demo.

`sendmail-smtp-jakarta` y `sendmail-spring-boot4-starter` contienen el único código fuente de los transportes y starters. `sendmail-smtp-javax` genera sus fuentes y pruebas durante la build sustituyendo los paquetes `jakarta.mail`/`jakarta.activation`/`org.eclipse.angus.mail` por sus equivalentes `javax`/`com.sun`; los starters Boot 2/3 compilan las fuentes, recursos y pruebas del starter Boot 4 contra su línea de Spring. Edita solo los módulos canónicos y mantén ese código compatible con Java 8.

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

GitHub Actions comprueba, en runners hospedados por GitHub, JDK 8/17/21, compatibilidad de los starters, integración Docker, cobertura, secretos en fuentes e historial completo, auditoría y los artefactos de distribución. El control `verified` exige que todos terminen correctamente. Un workflow Windows independiente comprueba todos los módulos con `mvnw.cmd` en `windows-2022`; es informativo y no forma parte de `verified`. La auditoría se repite semanalmente y reutiliza la base NVD entre ejecuciones. La primera carga usa los ficheros oficiales de NVD; después se exige una actualización por API antes del análisis. El secreto de repositorio `NVD_API_KEY` acelera esas actualizaciones. Todas las acciones se fijan a SHA completo y GitHub bloquea las que no lo están. Cuando `main` declara una versión `X.Y.Z` y Verify pasa, se prepara un borrador de GitHub Release; publicarlo lanza la publicación firmada en Maven Central, que exige ese CI aprobado para el mismo commit y crea el tag. El detalle está en [las releases](docs/releases.md).

Las integraciones crean y eliminan un Mailpit temporal mediante Docker CLI. Por defecto usan `localhost` y publican puertos en loopback. Para un daemon remoto, configura Docker CLI y `SENDMAIL_TEST_DOCKER_HOST` con el host accesible de sus puertos publicados; en ese caso los puertos temporales se publican en las interfaces del daemon. Si las pruebas se ejecutan dentro de un contenedor conectado a una red Docker, `SENDMAIL_TEST_DOCKER_NETWORK` une Mailpit a esa red y lo direcciona por nombre de contenedor, sin publicar puertos; el CI lo configura automáticamente en el runner.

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
