# Changelog

## 0.2.3 — sin publicar

### Seguridad y correcciones

- Una entrada de destinatario con varias direcciones (`"victima@x.com,atacante@y.com"`) ya no añade destinatarios en silencio: cada elemento de `to`, `cc` y `bcc` debe ser una única dirección. Antes, una aplicación que pasara un campo de formulario como destinatario permitía a un tercero añadir direcciones.
- El píxel de seguimiento se insertaba en un punto incorrecto (rompiendo `</body>`) si el HTML contenía caracteres cuyo paso a minúsculas cambia la longitud, como `İ`.
- Un fallo local (adjunto ilegible) durante el intento de prueba ya no cierra el corte sin haber contactado con el servidor, ni reinicia la cuenta de fallos seguidos.

### Mantenimiento

- CI: el check obligatorio pasa a usar OSV-Scanner sobre el SBOM CycloneDX; la auditoría NVD queda como informativa porque las caídas de la API de NVD bloqueaban las fusiones.
- Actualiza Byte Buddy 1.18.17 (pruebas) y `actions/setup-java` 6.2.0 en los workflows (sustituye a las PR #21 y #22 de Dependabot).
- Actualiza GreenMail 2.1.15 (pruebas) y los plugins build-helper 3.8.0, exec 3.7.0, flatten 1.9.0 y animal-sniffer 1.29.1.
- Las pruebas de `remote-fs` usan JSch 2.28.8 y Commons Net 3.13.0 en lugar de las versiones antiguas (0.2.20 y 3.9.0) que trae `remote-fs-ftp` 0.2.0.

## 0.2.2 — 2026-10-23

### Mantenimiento

- Actualiza el starter de Spring Boot 4 a 4.1.2.
- Añade una integración SFTP real para verificar la descarga y reutilización segura de adjuntos con `remote-fs`.
- Ejecuta CI y releases en runners hospedados por GitHub; evita exponer infraestructura propia a pull requests públicas.

### Correcciones

- Un adjunto que no se puede leer (fichero ausente, descarga remota fallida) ya no cuenta como fallo del servidor: antes, cinco envíos con un adjunto roto abrían el corte y bloqueaban durante 30 s todos los demás correos.
- Si el intento de prueba tras abrirse el corte lanzaba un `Error`, el corte quedaba abierto para siempre; ahora se vuelve a probar en el siguiente envío.
- Las cabeceras personalizadas con caracteres no ASCII (tildes, eñes) se enviaban sin codificar y llegaban corruptas; ahora se codifican según RFC 2047.

## 0.2.1 — 2026-10-17

### Novedades

- `sendAsync` espera entre reintentos con un temporizador interno: una petición que espera su reintento no ocupa hilos del pool. Cancelar el future o cerrar el cliente detiene los reintentos pendientes.
- Las esperas entre reintentos varían hasta un 20 % por defecto (`RetryPolicy.Builder.jitter`, propiedad `sendmail.retry.jitter`).
- Corte tras fallos seguidos (`CircuitBreakerPolicy`), activo por defecto: tras 5 fallos seguidos de red o 4xx, los envíos terminan al momento con `CIRCUIT_OPEN` durante 30 s y después se prueba un intento. Se configura con `DefaultEmailClient.Builder.circuitBreaker`, un bean `CircuitBreakerPolicy` o las propiedades `sendmail.circuit-breaker.*`, y se desactiva con `CircuitBreakerPolicy.disabled()`. `isCircuitOpen()` permite usarlo en health checks.

### Mantenimiento

- Actualiza las dependencias Maven y las acciones de GitHub propuestas por Dependabot.

## 0.2.0 — 2026-10-16

### Cambios incompatibles

- El transporte ya no cierra los adjuntos: quien crea una fuente la cierra. Las peticiones pueden reintentarse y los adjuntos compartirse en un lote.
- `EmailRequest.Builder.build()` exige al menos un destinatario.
- `EmailResult` elimina `getCleanupErrors()` y `withCleanupError()`.
- `sendBatch` usa el executor proporcionado por el consumidor y el hilo llamador trabaja como un worker más.
- El cliente reintenta por defecto los fallos transitorios; un error 4xx o una conexión rechazada tarda hasta unos 3 s más en devolverse.

### Novedades

- `MailTransport.openSession()` y `MailSession`: `SmtpMailTransport` reutiliza una conexión por sesión, la verifica con NOOP, reconecta tras un fallo y cada `maxMessagesPerConnection` mensajes (100 por defecto).
- Los lotes abren una sesión por worker: 1 000 correos con 4 workers pasan de 1 000 conexiones SMTP a unas 12.
- Reintentos activados por defecto con `RetryPolicy.defaults()`: 3 intentos con esperas de 1 s y 2 s, solo para respuestas 4xx y conexiones rechazadas. `RetryPolicy.none()` los desactiva; `DefaultEmailClient.builder()` permite configurarlos junto al executor.
- Starters: propiedades `sendmail.smtp.max-messages-per-connection` y `sendmail.retry.*`; un bean `RetryPolicy` propio tiene prioridad.
- `RemoteAttachmentSource` se documenta como reutilizable: una descarga por fuente para todos los envíos que la usan.

### Mantenimiento

- `sendmail-smtp-javax` se genera desde las fuentes Jakarta y los starters Boot 2/3 compilan las fuentes del starter Boot 4: una sola copia del código.
- El cuerpo del mensaje y de las partes MIME se construye con un único método.
- Los workers de lote tienen hilos daemon con nombre (`sendmail-batch-N`).
- Releases: tras Verify en `main` con una versión `X.Y.Z` se prepara un borrador de GitHub Release; publicarlo aprueba la release, crea el tag, despliega en Maven Central, adjunta la distribución y abre el PR a la siguiente `-SNAPSHOT`.
- CI: todos los jobs se ejecutan en un runner self-hosted Linux y la integración une Mailpit a la red Docker del runner (`SENDMAIL_TEST_DOCKER_NETWORK`). Un workflow Windows informativo, fuera de `verified`, comprueba los módulos en un runner Windows propio.

## 0.1.0 — 2026-10-07

### Compatibilidad y distribución

- Conserva Java 8 para core, javax, remote-fs, demo y Boot 2; Java 17 para Jakarta y Boot 3/4.
- Actualiza JavaMail javax a 1.6.8 y separa Jakarta Mail 2.1.5 de su proveedor Angus 2.0.5.
- Actualiza Activation, Spring Boot 3/4 y las herramientas Maven; Boot 2 utiliza Spring 5.3.39.
- Añade versiones Maven resueltas, JAR de fuentes/Javadoc, nombres de módulo automáticos y timestamp fijo.
- Añade matriz CI JDK 8/17/21, cobertura mínima, Animal Sniffer, SBOM, auditoría de dependencias, Gitleaks y Renovate.
- Migra a GitHub Actions con controles obligatorios, acciones fijadas por SHA y escaneo del historial completo.
- Usa remote-fs 0.1.0 de Maven Central y añade licencia Apache 2.0 a metadatos y artefactos.
- Conserva Spring Boot 2/3 mediante perfiles explícitos; la compilación principal Java 17 utiliza Boot 4.
- Añade BOM, Maven Wrapper 3.9.16 con checksum, avisos Apache en los tres JAR y validación de los 22 archivos públicos.
- Incorpora publicación firmada en Central, control del CI para el mismo commit y tag posterior a la publicación confirmada.
- Excluye demo y starters Boot 2/3 de la primera distribución pública; mantiene su código y pruebas.
- Mantiene las dependencias de pruebas fuera de la gestión heredada del BOM público.

### Correcciones

- Genera Date, MIME y Message-ID antes de SMTP y conserva Unicode en asunto, cuerpo y adjuntos.
- Codifica nombres de personas y adjuntos explícitamente en UTF-8, incluso con una codificación predeterminada ASCII o Windows-1252.
- Valida destinatarios, configuración y cabeceras; exige STARTTLS y verifica identidad TLS.
- Respeta AUTH deshabilitado; conserva propiedades TLS del consumidor y protocolos de la JVM.
- Activa STARTTLS por defecto y rechaza AUTH sin cifrado salvo aceptación explícita del consumidor.
- Corrige CVE-2026-24400 en AssertJ actualizando a 3.27.7 y amplía la auditoría/SBOM a dependencias de pruebas.
- Retira Testcontainers y su transporte con componentes HTTP vulnerables; las cuatro integraciones utilizan un helper compartido basado en Docker CLI.
- Conserva causas y distingue errores de limpieza de mensajes aceptados.
- Limita la concurrencia asíncrona, respeta propiedad del executor y mantiene orden y resultados reales de lotes fail-fast.
- Rechaza lotes con más de 64 hilos y conserva errores graves después de cerrar los adjuntos.
- Detiene lotes antes de iniciarlos si el hilo está interrumpido y conserva la interrupción durante su ejecución.
- Integra adjuntos remotos con conexiones/sesiones actuales de remote-fs, instantáneas reabribles y limpieza de descargas fallidas.
- Respeta beans propios en todos los starters y elimina dependencias obligatorias de proveedores remotos.
- Corrige codificación y escape del tracking; copia bytes de adjuntos y normaliza cuerpos nulos.
- Sustituye MailHog por Mailpit local; la demo informa fallos y elimina temporales.

### Migración y límites conocidos

- La integración remote-fs cambia de `Credentials` a `RemoteConnection`; véase [migración](docs/migration.md).
- Las fuentes remotas pertenecen a un solo envío; usa una nueva para cada reintento.
- Se mantienen riesgos upstream de Spring en las líneas 2/3, documentados en [SECURITY.md](SECURITY.md).
- Las credenciales detectadas en el historial antiguo deben rotarse.
