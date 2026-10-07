# Contribuir a SendMail

Respeta el nivel de Java de cada módulo. Core, javax, remote-fs, demo y Boot 2 compilan para Java 8; Jakarta y Boot 3/4, para Java 17. Los dos adaptadores SMTP deben mantener el mismo comportamiento y los starters deben respetar beans del consumidor.

## Preparación

Usa el Maven Wrapper (`./mvnw` o `mvnw.cmd`), JDK 8 para comprobar la rama heredada, JDK 17/21 para el reactor completo y Docker CLI con un daemon disponible para la integración. La API de remote-fs se descarga de Maven Central. El wrapper fija Maven 3.9.16 y verifica su checksum.

No guardes credenciales en pruebas ni en ejemplos. Utiliza direcciones `example.test`, servidores aislados y valores de prueba. Los formatos y finales de línea se describen en `.editorconfig` y `.gitattributes`.

## Validación de cambios

```bash
./mvnw -ntp clean verify
./mvnw -ntp clean verify -Pintegration
./mvnw -ntp clean verify "-Pspring-boot2,spring-boot3,integration"
./mvnw -ntp package -Psbom -DskipTests
git diff --check
```

Ejecuta `clean verify` con el JDK de cada línea afectada. Añade pruebas de regresión para comportamientos relevantes: MIME serializado, validación, límites de concurrencia, limpieza de recursos y precedencia de autoconfiguración. La cobertura mínima por módulo de librería es 90 % tanto de líneas como de ramas.

Las pruebas de integración deben fallar si se solicita el perfil y falta Docker. No desactives controles de seguridad globalmente para hacer pasar una prueba. Los servidores locales pueden utilizar certificados de sandbox con confianza explícita y limitada al test.

Actualiza README, migración y changelog si cambia la API, una dependencia pública o la propiedad de un recurso. La auditoría de seguridad puede bloquear las líneas Spring heredadas: documenta y evalúa el aviso en vez de añadir supresiones indiscriminadas.

## Distribución

Los POM instalados resuelven `revision` mediante Flatten. Se adjuntan fuentes y Javadoc, y los archivos Maven llevan una fecha fija de construcción para favorecer reproducibilidad. Verifica también un consumidor externo al reactor.

Antes de una publicación estable revisa licencias de dependencias, versión final y soporte de las líneas heredadas. SendMail utiliza Apache 2.0. El CI actual genera artefactos revisables y no contiene credenciales de despliegue.
