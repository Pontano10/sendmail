# Changelog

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
