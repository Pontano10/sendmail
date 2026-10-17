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

Entre releases, `main` declara la siguiente versión de desarrollo `X.Y.Z-SNAPSHOT` y el changelog tiene su sección `## X.Y.Z — sin publicar`.

1. **Preparar.** En un PR, cambia `revision` a `X.Y.Z` (sin `-SNAPSHOT`), completa la sección `## X.Y.Z` del changelog y actualiza la documentación. Para un salto de minor o major, renombra también el encabezado del changelog. Mergea cuando **Verify** esté en verde: `main` exige PR y el check `verified`.
2. **Borrador automático.** Cuando Verify termina bien en ese commit de `main`, **Prepare release** comprueba que `vX.Y.Z` no existe ni está en Maven Central, construye y valida los 22 archivos y crea un borrador de GitHub Release `vX.Y.Z` con las notas de la sección del changelog y la distribución sin firmar adjunta. Si se mergea otro commit antes de aprobar, el borrador se rehace sobre el nuevo commit.
3. **Aprobar.** Revisa el borrador en *Releases* y pulsa **Publish release**. Es la aprobación: GitHub crea el tag `vX.Y.Z` sobre el commit verificado. Hasta entonces no se publica nada. El plan actual no admite revisores obligatorios en entornos de repos privados; por eso la aprobación es publicar el borrador.
4. **Publicar.** **Publish to Maven Central** se lanza con la release publicada. Comprueba que el tag está en `main`, que su `revision` coincide, que Verify pasó en ese commit y que la versión no existe en Central. Después ejecuta pruebas, firma, valida y despliega con `autoPublish=true`, esperando el estado **published** hasta 30 minutos. El entorno `maven-central` acepta despliegues desde `main` y desde tags `v*`.
5. **Cerrar.** El flujo sustituye los adjuntos de la release por la distribución publicada, añade el enlace a Central y abre un PR `chore/next-X.Y.(Z+1)-SNAPSHOT`. Ese PR fecha la entrada del changelog y abre la sección de la siguiente versión. GitHub deja en espera («action_required») los workflows de los PR abiertos con `GITHUB_TOKEN`; el flujo los aprueba y activa el auto-merge, así que el PR se mergea solo cuando pasa `verified`. Si la aprobación falla, deja un aviso en la ejecución y basta con aprobarlos desde el PR.
6. Verifica las coordenadas públicas, checksums, firmas y la resolución desde un consumidor con caché vacía, sin credenciales ni repositorios adicionales. Java 8 debe resolver javax; Java 17+ debe resolver Jakarta y Boot 4.

Si la publicación falla después de aprobar, consulta el estado en Central y usa **Re-run failed jobs** en la misma ejecución. Para repetirla completa, ejecuta **Publish to Maven Central** manualmente desde `main` con la versión: solo funciona si la GitHub Release `vX.Y.Z` ya está publicada.

### Ajustes del repositorio

- `main` protegida: requiere PR, el check `verified` actualizado con `main` y conversaciones resueltas; prohíbe force-push y borrado. Los administradores pueden saltársela en una emergencia.
- Las ramas se borran automáticamente al mergear y el auto-merge está activado.
- **Dependabot** propone cada lunes las actualizaciones de Maven y de las acciones, agrupadas. Las *patch* y *minor* se mergean solas cuando pasa `verified` (workflow `dependabot-auto-merge.yml`); las *major* quedan abiertas para revisarlas. `.github/dependabot.yml` mantiene las restricciones de compatibilidad: Java 8, una línea de Spring Boot por starter y las versiones excluidas de dependency-check. Las ejecuciones de Dependabot no reciben secretos, así que la auditoría NVD se actualiza sin clave.
- Actions tiene permisos de solo lectura por defecto y puede crear PR (necesario para el bump).
- Entorno `maven-central`: ramas `main` y tags `v*`; sus secretos solo están disponibles allí.
- Todos los jobs usan un runner propio `[self-hosted, Linux, X64]` registrado en este repositorio. Necesita bash, git, curl, python3, la CLI `gh` y Docker accesible para el usuario del runner (Gitleaks e integración con Mailpit); `setup-java` instala los JDK. Con un solo runner los jobs se ejecutan en serie.
- El workflow **Windows** comprueba todos los módulos con `mvnw.cmd` y JDK 21 en un runner `[self-hosted, Windows, X64]`, que puede estar apagado. Es informativo: no forma parte de `verified` ni condiciona Prepare release o la publicación, y no usa secretos. Ese runner debe ejecutarse como servicio con un usuario local sin privilegios de administrador; retíralo si el repositorio pasa a ser público o admite PR de terceros.

El perfil `release` por sí solo espera a `validated` y no publica automáticamente. La activación explícita de `central.autoPublish` pertenece al workflow. Para un preflight local sin firma ni subida:

```bash
./mvnw -ntp -Drevision=0.2.0 clean verify
python3 scripts/check-artifacts.py --version 0.2.0
```

`target/distribution` contiene el payload sin firma y `SHA256SUMS`. El script comprueba versiones resueltas, bytecode Java 8/17, fuentes, Javadoc y textos de licencia; usa un directorio vacío para no mezclar versiones.

Si falla una ejecución tras subir el bundle, consulta primero su estado en Central. No interpretes un HTTP 404 público durante el procesamiento como una publicación fallida. Si la publicación terminó pero falló el tag, vuelve a ejecutar solo los jobs fallidos para terminar la misma release; no vuelvas a enviar una versión ya publicada.
