# Migración a 0.1.0

Esta revisión conserva las variantes Java 8/17 del proyecto modular y cambia comportamientos que antes podían producir fallos silenciosos o envíos duplicados.

## SMTP y configuración

La API `javax.mail` continúa en `sendmail-smtp-javax`, aunque la coordenada del proveedor sea `com.sun.mail:jakarta.mail:1.6.8`. La rama 1.6 sigue usando paquetes `javax`; Jakarta 2.x usa paquetes `jakarta`. No añadas los dos transportes al mismo classpath.

`SmtpConfig.build()` rechaza host ausente, puerto inválido, tiempos de espera no positivos y autenticación sin credenciales. En un servidor de pruebas sin autenticación ni TLS declara `auth(false).tlsMode(TlsMode.NONE)`. Un username ya no activa AUTH cuando lo has deshabilitado.

`STARTTLS` es ahora el valor predeterminado y exige TLS. AUTH con `NONE` se rechaza salvo aceptación explícita mediante `allowInsecureAuthentication(true)`; no utilices esta excepción en producción. Se verifica la identidad del servidor por defecto y los protocolos activos se toman de JSSE. Los campos tipados prevalecen sobre propiedades JavaMail equivalentes. Para una CA privada instala su certificado en el truststore apropiado. Los overrides de confianza utilizados en las pruebas son exclusivos del sandbox.

CR/LF/NUL y las cabeceras estructurales personalizadas se rechazan al construir la petición. Usa `from()`, `subject()` y los demás campos específicos. Los mensajes generan Date, MIME y Message-ID antes de enviarse.

## Resultados y concurrencia

`EmailResult` incorpora `getCause()` y `getCleanupErrors()`. Un error de cierre no cambia una aceptación SMTP en fallo. Trata sus diagnósticos de forma separada para evitar duplicados.

`EmailClient` extiende `AutoCloseable` con un método predeterminado. Usa try-with-resources para el cliente predeterminado, que ahora posee un executor limitado en lugar del pool global. Un executor proporcionado por el consumidor no se cierra.

En un lote se conserva el orden y se valida toda la entrada antes del envío. El máximo de `parallelism` es 64 y los valores superiores se rechazan. `failFast` detiene nuevas tareas y espera las que ya estaban en curso; un envío que terminó correctamente no se etiqueta como abortado. Las interrupciones mantienen el indicador del hilo. Cancelar no garantiza que el servidor no haya recibido un mensaje.

## remote-fs

El adaptador utiliza `remote-fs-api:0.1.0` de Maven Central, `RemoteConnection`, `RemoteFsSession` y `TransferResult`. Sustituye la antigua API `Credentials`:

```java
// Con una conexión explícita:
AttachmentSource source = new RemoteAttachmentSource(path, connection, mimeType);

// Con un RemoteFsClient del consumidor y su conexión predeterminada:
AttachmentSource source = new RemoteAttachmentSource(remoteFsClient, path, mimeType);
```

La interfaz extensible ahora es:

```java
boolean copy(String source, String destination, RemoteConnection connection)
        throws IOException;
```

Añade el proveedor remote-fs necesario a tu aplicación. La integración ya no arrastra SMB y S3 obligatoriamente. El cliente suministrado se conserva y cada sesión se cierra.

Las fuentes remotas son de un solo envío. `close()` es terminal; una nueva llamada a `openStream()` después de cerrar falla. Dentro del mismo envío se puede reabrir la instantánea sin repetir la descarga. Para reintentar crea una nueva fuente. Las descargas fallidas eliminan los temporales parciales y conservan sus causas.

## Spring y demo

Elige un starter por aplicación. Las dependencias Spring de compilación son opcionales: el BOM de tu aplicación debe proporcionar y actualizar Spring. Boot 2 se conserva para Java 8 con los riesgos descritos en [SECURITY.md](../SECURITY.md). Boot 3 y Boot 4 requieren Java 17. Boot 2 y 3 se compilan mediante los perfiles `spring-boot2` y `spring-boot3`; el reactor predeterminado en JDK 17+ incluye Boot 4.

El starter respeta un cliente, transporte o configuración definidos por el consumidor. No se intenta crear otra configuración SMTP si ya has proporcionado un transporte o cliente.

La demo usa Mailpit, no crea `.env` automáticamente y devuelve fallo cuando SMTP rechaza un envío. Instala primero los módulos que necesita antes de ejecutar `exec:java`, como se indica en el README.
