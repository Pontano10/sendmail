# Comprobaciones de calidad

## Seguimiento de 0.2.2-SNAPSHOT (23 de octubre de 2026)

| Ejecución | Resultado |
| --- | --- |
| JDK 21.0.2, `clean verify`, `mail.mime.charset=US-ASCII` | Los 8 módulos compilan y verifican; 110 pruebas unitarias, cero fallos, y se cumplen los umbrales de cobertura. Boot 4.1.2 resuelve y arranca su autoconfiguración. |
| JDK 21.0.2, Docker 23.0.5, `-Pintegration clean verify` | 110 pruebas unitarias y 7 integraciones, cero fallos: 3 SMTP para javax, 3 para Jakarta y 1 con el proveedor SFTP real de `remote-fs`. La prueba SFTP también pasa 3 ejecuciones consecutivas y exige verificación estricta de la clave de host. |
| `git diff --check` | Sin errores de espacios o conflictos. |

La auditoría NVD de referencia se completó en [Verify](https://github.com/construk/Sendmail/actions/runs/39873112790) el 22 de octubre de 2026 a las 23:44 UTC con Boot 4.1.2 y Dependency-Check 12.2.2. Analizó 34 dependencias: cero hallazgos activos y una coincidencia falsa positiva suprimida de forma exacta.

Los apartados siguientes documentan las revisiones históricas de 0.2.0 y 0.1.0.

Evidencia de las revisiones de 0.2.0 (16 de octubre de 2026) y 0.1.0 (7 de octubre de 2026), en Windows con Maven Wrapper 3.9.16 y Docker. Renueva estas comprobaciones cuando cambien código, dependencias o plataformas.

## Revisión 0.2.0 (16 de octubre de 2026)

Comprobaciones locales en Windows con Maven Wrapper 3.9.16 tras reutilizar conexiones, añadir reintentos y generar los módulos javax y Boot 2/3 desde fuentes compartidas.

| Ejecución | Resultado |
| --- | --- |
| JDK 8.0.291, clean verify, perfil spring-boot2 | Core, javax generado, remote-fs, demo y Boot 2 en verde; Animal Sniffer sin hallazgos |
| JDK 17.0.4.1, clean verify, perfiles spring-boot2,spring-boot3 | Todos los módulos en verde |
| JDK 21.0.2, clean verify, perfiles spring-boot2,spring-boot3, `mail.mime.charset=US-ASCII` | 107 pruebas unitarias, cero fallos; `check-artifacts.py --version 0.2.0` valida los 22 archivos públicos |
| Core + Jakarta repetidos 12 veces | Cero fallos en las pruebas de concurrencia, interrupción y reintento |
| JDK 21.0.2, perfiles spring-boot2,spring-boot3,integration; Docker 23.0.5 | 4 integraciones SMTP contra Mailpit en verde |
| Integración javax (JDK 8.0.291) y Jakarta (JDK 21.0.2) | 3 + 3 en verde, incluido un lote de 7 mensajes por STARTTLS con `maxMessagesPerConnection(2)` y 2 workers |

| Módulo | Unitarias | Líneas | Ramas |
| --- | ---: | ---: | ---: |
| core | 35 | 97.76 % | 95.27 % |
| smtp-javax | 23 | 97.65 % | 91.46 % |
| smtp-jakarta | 23 | 97.65 % | 91.46 % |
| remote-fs | 8 | 100 % | 100 % |
| spring-boot2/3/4-starter | 6 cada uno | 100 % | 95.65 % |

La auditoría NVD de 0.2.0 pasa en el CI del runner self-hosted (Verify #19 sobre `main`, commit `ef58468`, junto con unitarias JDK 8/17/21 e integración).

Tras la publicación, el 17 de octubre de 2026, dos consumidores externos resolvieron 0.2.0 desde Maven Central con un repositorio local vacío y sin mirrors, y enviaron correo a Mailpit 1.31.4:

| Consumidor | Resultado |
| --- | --- |
| JDK 8.0.291: BOM, `sendmail-smtp-javax` y `sendmail-remote-fs` (con `remote-fs-api` 0.1.0) | Lote de 3 mensajes aceptado; un `RemoteAttachmentSource` compartido se descargó una sola vez; asunto con «España» y dos adjuntos por mensaje intactos |
| JDK 17.0.4.1: Spring Boot 4.1.1, BOM y `sendmail-spring-boot4-starter` | `EmailClient` autoconfigurado desde `sendmail.smtp.*`; mensaje HTML aceptado |

La demo del tag `v0.2.0` (`SENDMAIL_DEMO_MODE=all`, JDK 21.0.2) envió sus seis ejemplos a Mailpit con respuesta 250, con los adjuntos y destinatarios CC esperados. La sección siguiente describe la revisión de 0.1.0.

## Compatibilidad comprobada

| Ejecución | Resultado |
| --- | --- |
| JDK 8.0.291, clean verify, perfil spring-boot2 | 51 unitarias; módulos Java 8 y starter heredado |
| JDK 17.0.4.1, clean verify, perfiles spring-boot2,spring-boot3 | 77 pruebas unitarias; todos los módulos |
| JDK 21.0.2, clean install, perfiles spring-boot2,spring-boot3,integration | 77 unitarias y 4 SMTP Docker; todos los módulos |
| Consumidor Maven externo, Java 8, Boot 2.7.18 / Spring 5.3.39 | Compila, carga javax.mail y crea/cierra el contexto |
| Consumidor Maven externo, Java 17, Boot 3.5.16 / Spring 6.2.19 | Compila, carga jakarta.mail y crea/cierra el contexto |
| Consumidor Maven externo, Java 17, Boot 4.1.1 / Spring 7.0.9 | Compila, carga jakarta.mail y crea/cierra el contexto |
| Demo en modo all contra Mailpit aislado | Seis mensajes aceptados y capturados en su API |

Las 81 pruebas finales tienen cero fallos, errores y omisiones. Las unitarias fuerzan `mail.mime.charset=US-ASCII` para comprobar que los nombres internacionales se codifican en UTF-8 independientemente del valor predeterminado. Animal Sniffer detecta llamadas a API posteriores a Java 8. Los consumidores externos usan POM instalados, su propio BOM Spring y remote-fs-api 0.1.0 publicado en Maven Central.

Estas versiones locales de JDK describen el entorno de prueba; mantén actualizados los parches de tu JVM de producción. GitHub Actions utiliza Temurin de las líneas 8/17/21.

## Cobertura por módulo

Se exige 90 % de líneas y 90 % de ramas por módulo de librería. La demo se valida contra Mailpit y queda fuera del umbral.

| Módulo | Unitarias | Líneas | Ramas |
| --- | ---: | ---: | ---: |
| core | 22 | 98.52 % | 94.67 % |
| smtp-javax | 16 | 97.92 % | 92.71 % |
| smtp-jakarta | 16 | 97.92 % | 92.71 % |
| remote-fs | 8 | 100 % | 100 % |
| spring-boot2-starter | 5 | 100 % | 94.12 % |
| spring-boot3-starter | 5 | 100 % | 94.12 % |
| spring-boot4-starter | 5 | 100 % | 94.12 % |

Informes en `<módulo>/target/site/jacoco/index.html`: [core](../sendmail-core/target/site/jacoco/index.html), [javax](../sendmail-smtp-javax/target/site/jacoco/index.html), [Jakarta](../sendmail-smtp-jakarta/target/site/jacoco/index.html) y [remote-fs](../sendmail-remote-fs/target/site/jacoco/index.html).

## Contratos comprobados

- MIME real: Unicode, nombres no latinos en remitente/Reply-To/adjuntos, Message-ID, Date, cuerpos alternativos, adjuntos binarios y BCC ausente de cabeceras.
- Validación: direcciones, inyección, cuerpos no soportados, AUTH explícito, credenciales incorrectas y rechazo de AUTH sin TLS.
- TLS: STARTTLS predeterminado y obligatorio, rechazo de certificados no confiables, identidad del servidor y SSL de sandbox.
- Red: timeout de un servidor sin saludo, con causa original conservada.
- Recursos: cierre por identidad, errores graves propagados tras limpiar, aceptación SMTP conservada ante fallos de cierre y temporales/sesiones eliminados.
- remote-fs: carga binaria por SFTP real con host key verificada; el adjunto sigue disponible desde caché después de borrar el origen remoto.
- Concurrencia: orden, límite del lote, saturación de la cola asíncrona, fail-fast, envíos en curso e interrupciones.
- Spring: propiedades y opción de autenticación insegura, beans propios, proveedor externo y rechazo de configuración inválida.

Las seis integraciones SMTP comprueban SMTP y STARTTLS en ambas variantes y consultan la bandeja de Mailpit 1.31.4, cuya imagen está fijada por digest. La integración SFTP usa una imagen `atmoz/sftp` fijada por digest, comprueba la clave pública del host y valida una descarga binaria. Las fixtures Docker usan la CLI, limitan la duración de sus procesos y eliminan contenedores y temporales al terminar. El certificado SMTP incorpora el host para conservar la verificación de identidad.

GreenMail dispone de 10 segundos para iniciar el servidor de pruebas: la inicialización SSL superó su límite predeterminado de 2 segundos en un runner Windows con JDK 21. Este margen de arranque no modifica los timeouts SMTP ni las comprobaciones de confianza e identidad.

## Artefactos y configuración

Se generaron ocho conjuntos de JAR binario, fuentes y Javadoc, más POM con versiones resueltas. Los 24 JAR de 0.1.0 coinciden por SHA-256 con una compilación limpia en otro directorio y las mismas entradas/JDK. Los tres tipos de JAR incluyen Apache LICENSE y NOTICE.

La distribución pública contiene siete coordenadas Maven y 22 archivos principales: parent, BOM y cinco librerías. `scripts/check-artifacts.py` valida versiones resueltas, bytecode 52/61, fuentes, Javadoc, los avisos Apache y genera SHA256SUMS. La demo y los starters Boot 2/3 quedan fuera de Central. La firma y la publicación se ejecutan en el [workflow de release](releases.md) después de aprobar Verify para el mismo commit.

Se repitió la matriz local con el wrapper: Java 8 y Boot 2, Java 17 y todos los starters, Java 21 con las 81 pruebas incluidas las cuatro Docker. Dos consumidores independientes importaron el BOM e instalaron los artefactos locales de 0.1.0: Java 8/javax/remote-fs y Java 17/Boot 4.1.1/Spring 7.0.9/Jakarta. El BOM efectivo gestiona exactamente cinco módulos SendMail, sin dependencias de pruebas ni versiones de plataforma adicionales. La resolución pública con caché vacía se comprueba tras la publicación.

Se comprobaron la sintaxis YAML, la semántica de GitHub Actions con actionlint 1.7.12, ambos Docker Compose y `git diff --check`. La matriz configurada incluye Linux/Windows y JDK 8/17/21. Los resultados anteriores corresponden a ejecución local; las ejecuciones remotas se consultan en [GitHub Actions](https://github.com/construk/Sendmail/actions).

El inventario CycloneDX predeterminado está en [bom.json](../target/bom.json) y [bom.xml](../target/bom.xml). Para incluir los starters heredados en el inventario activa también sus perfiles. La distribución JPMS completa no está soportada por el paquete compartido entre core y transporte; los consumidores comprobados usan classpath.

## Seguridad y límites

Gitleaks 8.30.1 pasa en fuentes. El historial nuevo se escanea antes de subirlo y el CI repite el control sobre todas las referencias. Se conservan las reglas estándar y una regla adicional para passwords SMTP en archivos de entorno; no hay secretos de producción en ejemplos o pruebas.

Dependency-Check 12.2.2 actualizó NVD el 22 de octubre de 2026 a las 23:44 UTC y analizó 34 dependencias, incluidas las de pruebas. La auditoría CI pasó el umbral CVSS ≥ 7 con cero hallazgos activos y una coincidencia falsa positiva en la lista suprimida: CVE-2023-22551, que NVD asigna al proyecto FTP en C, se había emparejado con el PURL de `remote-fs-ftp:0.1.0` por el nombre `ftp`. La [referencia primaria del CVE](https://github.com/rovinbhandari/FTP/issues/8) muestra el servidor C vulnerable. La supresión requiere el PURL exacto y ese CVE, y el análisis falla si la regla deja de aplicarse. El resultado corresponde a la ejecución [Verify](https://github.com/construk/Sendmail/actions/runs/39873112790). AssertJ se actualiza a 3.27.7 para corregir CVE-2026-24400 y se retira el transporte Docker que incorporaba componentes HTTP vulnerables. No se utilizó `autoUpdate=false` para actualizar NVD. La versión 13.0.0 tiene una regresión sin clave NVD; se evita hasta publicarse su corrección.

La primera carga de una base vacía desde los ficheros oficiales NVD 2.0 terminó correctamente en 6 minutos y 53 segundos, sin clave API. El CI utiliza este arranque solo cuando no hay caché y exige después actualizar por API con `nvdValidForHours=0`. Los informes registran las fechas de actualización de la base.

La auditoría adicional de Spring heredado analiza 36 dependencias y **falla el umbral CVSS ≥ 7**: Boot 2.7.18 tiene 7 coincidencias, Framework 5.3.39 tiene 36 y Framework 6.2.19 tiene 17, de distintas severidades. Algunas coincidencias de familia requieren evaluar la funcionalidad afectada. No se aplican supresiones generales ni se declara segura esa línea por pasar pruebas funcionales.

Consulta [el informe predeterminado HTML](../target/dependency-check-report.html), [su JSON](../target/dependency-check-report.json), [el informe heredado HTML](../target-final-legacy-audit.html) y [SECURITY.md](../SECURITY.md). Son artefactos generados y no se versionan.

La publicación Maven se prepara en una fase posterior. Quedan riesgos upstream de Spring heredado y la rotación de credenciales antiguas. No se garantiza entrega final, reintento idempotente ni cobertura de todos los proveedores remotos contra servicios reales.
