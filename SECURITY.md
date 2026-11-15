# Seguridad

## Estado y soporte

La auditoría NVD del 22 de octubre de 2026 a las 23:44 UTC actualizó la base y analizó Boot 4.1.2 con Dependency-Check 12.2.2. El informe cubrió 34 dependencias: cero hallazgos activos y una coincidencia falsa positiva en la lista suprimida. La ejecución [Verify](https://github.com/construk/Sendmail/actions/runs/39873112790) pasó el umbral tras limitar esa supresión al PURL `pkg:maven/es.construk.fs/remote-fs-ftp@0.1.0` y a CVE-2023-22551.

| Línea | Estado de esta revisión |
| --- | --- |
| Compilación principal | Boot 4.1.2 y proveedor SFTP real: verificados funcionalmente. Auditoría NVD actualizada el 22 de octubre: 34 dependencias, cero hallazgos activos y una falsa coincidencia suprimida de forma exacta; el job de auditoría pasó |
| Spring Boot 2, perfil `spring-boot2` | 2.7.18 / Framework 5.3.39; compatibilidad Java 8 con vulnerabilidades upstream pendientes |
| Spring Boot 3, perfil `spring-boot3` | 3.5.16 / Framework 6.2.19; avisos posteriores con correcciones bajo soporte comercial |

Spring Boot 2 y 3 se mantienen como opciones explícitas de compatibilidad en el código fuente, fuera del BOM y de la primera distribución en Central. Su auditoría completa **falla el umbral CVSS ≥ 7**. No se añaden supresiones generales para ocultar avisos. La única supresión de esta revisión requiere simultáneamente el PURL exacto `pkg:maven/es.construk.fs/remote-fs-ftp@0.1.0` y CVE-2023-22551; el análisis falla si esa regla deja de aplicarse. El CVE afecta al [proyecto FTP en C](https://github.com/rovinbhandari/FTP/issues/8), no a la biblioteca Java Remote FS. Algunas coincidencias NVD afectan a funcionalidades MVC/WebFlux que los starters no incluyen; evalúa el classpath completo y la funcionalidad de la aplicación final.

Entre los avisos están [CVE-2025-41249](https://spring.io/security/cve-2025-41249/) y [CVE-2026-47890](https://spring.io/security/cve-2026-47890/). Para este último, la corrección pública es Framework 7.0.9 y la corrección 6.2.20 requiere soporte empresarial. Consulta los [avisos oficiales](https://spring.io/security/) y los requisitos de [Boot 3.5](https://docs.spring.io/spring-boot/3.5/system-requirements.html) y [Boot 4](https://docs.spring.io/spring-boot/system-requirements.html).

Las dependencias Spring de los starters son opcionales para que el BOM del consumidor controle sus versiones. Esto no corrige un Spring vulnerable en su aplicación. Para una aplicación nueva usa una plataforma con los parches pertinentes. SendMail sigue en desarrollo; no se ofrece todavía una política de soporte comercial o mantenimiento LTS.

La dependencia de pruebas AssertJ está actualizada a 3.27.7 para corregir [CVE-2026-24400](https://github.com/advisories/GHSA-rqfh-9r24-8c9r). La auditoría y el SBOM incluyen dependencias de pruebas. Las integraciones usan Docker CLI con un helper propio, sin el transporte HTTP incorporado por Testcontainers que contenía componentes vulnerables.

## Credenciales y transporte

El repositorio Git nuevo parte de un único commit inicial escaneado, sin importar el historial anterior. Las credenciales SMTP/SMB detectadas en revisiones antiguas deben revocarse o rotarse: retirar el historial de este repositorio no elimina copias anteriores ni revoca secretos.

Mantén secretos fuera de fuentes, ejemplos, informes y logs. Usa variables de entorno o un gestor de secretos; `.env` está ignorado. No actives debug SMTP en producción sin revisar el contenido del registro.

STARTTLS obligatorio es el valor predeterminado. También se admite SSL desde el inicio. Se verifican confianza e identidad del servidor y la JVM controla protocolos y autoridades de confianza. AUTH con `NONE` se rechaza salvo la opción explícita `allowInsecureAuthentication(true)`, reservada para entornos aislados cuyo riesgo acepta el consumidor. Los overrides de confianza de las pruebas no son ejemplos de producción.

Mailpit publica sus puertos de desarrollo en loopback. Las cabeceras y metadatos rechazan CR/LF/NUL; el tracking valida HTTP(S) y escapa HTML. La cola asíncrona y los lotes tienen límites de concurrencia. Estas medidas no sustituyen permisos, cuotas de adjuntos y validación de negocio en la aplicación.

## Comprobaciones

El check obligatorio `verified` exige el job `vulnerabilities`: genera el SBOM CycloneDX de todos los módulos (incluidas las dependencias de pruebas) y lo contrasta con [OSV.dev](https://osv.dev), que agrega la GitHub Advisory Database, mediante OSV-Scanner fijado por digest. Falla ante cualquier vulnerabilidad conocida. La auditoría NVD con Dependency-Check sigue ejecutándose en el job `dependencies`, pero es informativa: una caída de la API de NVD ya no bloquea fusiones ni publicaciones.

```bash
./mvnw -ntp -Psbom -DskipTests package
osv-scanner scan source --lockfile target/bom.json
```

```bash
# Compilación principal, JDK 17+:
./mvnw -ntp "-Psbom,dependency-audit" -DskipTests package dependency-check:aggregate
# Añadir también las líneas heredadas (mantiene sus hallazgos):
./mvnw -ntp "-Psbom,dependency-audit,spring-boot2,spring-boot3" -DskipTests package dependency-check:aggregate
gitleaks dir --redact --config .gitleaks.toml .
gitleaks git --redact --config .gitleaks.toml --log-opts="--all" .
```

La auditoría requiere JDK 11+, y JDK 17+ para incluir Jakarta y Boot 4. Se recomienda `NVD_API_KEY` para acelerar NVD. El CI inicializa una caché vacía desde los [ficheros oficiales NVD 2.0](https://nvd.nist.gov/vuln/data-feeds) y exige después la actualización por API con `nvdValidForHours=0`; las siguientes ejecuciones restauran la caché. Un análisis sin actualización debe identificar la fecha de la base utilizada; un fallo de descarga no equivale a un resultado seguro. Se usa Dependency-Check 12.2.2 hasta publicarse la corrección de la [regresión sin clave de 13.0.0](https://github.com/dependency-check/DependencyCheck/issues/8715).

GitHub Actions ejecuta estos controles en los cambios y semanalmente. La auditoría obligatoria cubre los módulos predeterminados, incluidas sus dependencias de pruebas, y bloquea CVSS ≥ 7 y errores de actualización. La compatibilidad heredada se comprueba funcionalmente por separado. Se analizan dependencias Java; el analizador de ensamblados .NET está desactivado porque las DLL nativas de Byte Buddy no son ensamblados .NET. Los informes completos se guardan como artefactos del CI; no contienen supresiones generales.

Para iniciar una base local vacía sin esperar la carga paginada completa, puedes ejecutar primero:

```bash
./mvnw -ntp -N -Pdependency-audit "-DnvdDatafeedUrl=https://nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-{0}.json.gz" dependency-check:update-only
```

A continuación ejecuta el análisis anterior añadiendo `-DnvdValidForHours=0`, sin `nvdDatafeedUrl`, para actualizar por API antes de analizar. No utilices este arranque repetidamente si ya tienes una base actualizada.

## Comunicación de problemas

Consulta [Security Advisories](https://github.com/construk/Sendmail/security/advisories). Si aparece la opción de informar una vulnerabilidad privada, utilízala; si no, contacta en privado con el mantenedor o la organización que te distribuye la librería. Incluye versión, módulo, reproducción mínima y alcance. No publiques credenciales ni datos reales de correo en una issue.
