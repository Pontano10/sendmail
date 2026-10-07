# Releases y Maven Central

SendMail utiliza el namespace `es.construk`, ya verificado para remote-fs, y el groupId `es.construk.sendmail`. Las versiones publicadas son inmutables.

## Artefactos de la primera distribución

- `sendmail-parent` y `sendmail-bom`: POM de construcción y alineación de versiones.
- `sendmail-core`, `sendmail-smtp-javax` y `sendmail-remote-fs`: Java 8+.
- `sendmail-smtp-jakarta` y `sendmail-spring-boot4-starter`: Java 17+.

La demo no se despliega. Los starters Boot 2/3 quedan fuera del BOM y de Maven Central por los hallazgos documentados en [SECURITY.md](../SECURITY.md); su código y sus comprobaciones de compatibilidad se conservan. No actives esos perfiles para una release.

Cada librería incluye binario, fuentes, Javadoc y POM; los tres JAR contienen Apache LICENSE y NOTICE. Los POM publicados resuelven la versión sin depender de `${revision}`. El BOM alinea únicamente SendMail: conserva el control del consumidor sobre Spring Boot y sus dependencias.

## Configuración de GitHub

El entorno `maven-central` permite despliegues desde `main`. Configura sus cuatro secretos, sin incluirlos en el repositorio o en la línea de comandos:

| Secreto | Contenido |
| --- | --- |
| `CENTRAL_USERNAME` | Usuario del token generado en Sonatype Central |
| `CENTRAL_PASSWORD` | Contraseña del mismo token |
| `GPG_PRIVATE_KEY` | Clave privada OpenPGP en formato ASCII armored |
| `GPG_PASSPHRASE` | Contraseña de esa clave |

La clave pública de firma debe estar disponible en un servidor de claves compatible con Central. Puede utilizarse la misma identidad de publicación y firma de remote-fs. GitHub no permite recuperar los valores de secretos ya guardados en otro repositorio: configura los valores originales. `NVD_API_KEY` es un secreto de **repositorio**, porque Verify debe acceder a él sin entrar en el entorno de publicación.

El workflow genera los settings de Maven mediante setup-java. El firmante Bouncy Castle lee la clave y contraseña desde `MAVEN_GPG_KEY` y `MAVEN_GPG_PASSPHRASE`, con `bestPractices=true`; no instala una clave privada persistente ni necesita GnuPG en el runner.

## Publicación

1. Actualiza `revision`, changelog y documentación para la versión `X.Y.Z` (también se acepta `X.Y.Z-SNAPSHOT` como versión de desarrollo previa).
2. Integra en `main` y espera a que **Verify** termine correctamente para ese mismo commit. Comprueba pruebas, cobertura, auditoría actualizada, Gitleaks y distribución.
3. Ejecuta **Publish to Maven Central** desde `main` indicando `X.Y.Z`, sin `v` ni `-SNAPSHOT`.
4. El flujo rechaza versiones o tags existentes, exige Maven 3.9.2+ y JDK 17+, ejecuta pruebas, firma y comprueba los 22 archivos de distribución antes de desplegar.
5. Central publica con `autoPublish=true` y el flujo espera al estado **published**, hasta 30 minutos. Solo después crea el tag anotado `vX.Y.Z` del commit publicado. El bundle firmado se conserva 30 días como artefacto de Actions.
6. Verifica las coordenadas públicas, checksums, firmas y la resolución desde un consumidor con caché vacía, sin credenciales ni repositorios adicionales. Java 8 debe resolver javax; Java 17+ debe resolver Jakarta y Boot 4.

El perfil `release` por sí solo espera a `validated` y no publica automáticamente. La activación explícita de `central.autoPublish` pertenece al workflow. Para un preflight local sin firma ni subida:

```bash
./mvnw -ntp -Drevision=0.1.0 clean verify
python3 scripts/check-artifacts.py --version 0.1.0
```

`target/distribution` contiene el payload sin firma y `SHA256SUMS`. El script comprueba versiones resueltas, bytecode Java 8/17, fuentes, Javadoc y textos de licencia; usa un directorio vacío para no mezclar versiones.

Si falla una ejecución tras subir el bundle, consulta primero su estado en Central. No interpretes un HTTP 404 público durante el procesamiento como una publicación fallida. Si la publicación terminó pero falló el tag, vuelve a ejecutar solo los jobs fallidos para terminar la misma release; no vuelvas a enviar una versión ya publicada.
