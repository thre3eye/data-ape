# Security Assessment Report

**Assessment:** `report-20261208081546`  
**Assessment date:** 2026-12-08  
**Status:** Complete for the checks defined by the generated security assessment plan

## Executive summary

| Area | Result |
| --- | --- |
| Maven CVE dependency assessment | 12 findings in `com.fasterxml.jackson.core:jackson-databind:2.19.4` (5 high, 7 medium) |
| npm CVE dependency assessment | 23 advisory findings in direct Angular and Karma dependencies (14 high, 9 medium) |
| CWE code assessment | 59 rules assessed: 5 found, 54 not found, 0 skipped, 0 pending |
| Application source changes | None |

The Maven CVE findings reference the Jackson Databind declaration in [`da-server-ng/pom.xml`](../da-server-ng/pom.xml#L26). The npm CVE findings concern direct Angular packages and the Karma development dependency. The CWE findings cover numeric precision and pagination in the Angular frontend, write authorization and security-event logging in the server, and caller-controlled MongoDB resource identifiers.

## Scope and method

- Continued the existing security assessment Action and used its generated security assessment plan and checklists.
- Reviewed the Java server and Angular frontend source/configuration for the plan's 59 CWE rules.
- Scanned eight direct Maven dependencies declared in `da-server-ng/pom.xml`, including its test-scoped dependencies. The Maven dependency-list command was attempted from the repository root, which has no POM; the plan's static POM fallback resolved the explicit versions.
- The generated plan specified a Maven CVE scan. A separate follow-up queried GitHub Security Advisories for all 25 direct npm dependencies (13 runtime and 12 development) using the versions resolved in [`da-frontend-ng/package-lock.json`](../da-frontend-ng/package-lock.json). Only direct dependencies were included in either scan; transitive dependencies were not assessed.
- Dependency advisories indicate affected package versions, not necessarily that the application uses the vulnerable feature or is exploitable. Some npm findings apply to server-side rendering or other specific features whose applicability was not established by this dependency scan.
- No remediation was performed as part of this assessment.

### Direct Maven dependencies in scope

| Dependency | Declared at |
| --- | --- |
| `org.mongodb:mongodb-driver-sync:5.14.0` | `da-server-ng/pom.xml:21` |
| `com.fasterxml.jackson.core:jackson-databind:2.19.4` | `da-server-ng/pom.xml:26` |
| `io.javalin:javalin:7.2.4` | `da-server-ng/pom.xml:31` |
| `commons-beanutils:commons-beanutils:1.11.0` | `da-server-ng/pom.xml:36` |
| `org.apache.commons:commons-configuration2:2.15.1` | `da-server-ng/pom.xml:41` |
| `ch.qos.logback:logback-classic:1.6.6` | `da-server-ng/pom.xml:46` |
| `org.junit.jupiter:junit-jupiter:5.14.4` (test scope) | `da-server-ng/pom.xml:51` |
| `org.mockito:mockito-core:5.24.0` (test scope) | `da-server-ng/pom.xml:57` |

## Maven CVE findings

All findings below are reported against Jackson Databind `2.19.4`, declared at `da-server-ng/pom.xml:26`. The listed fixed versions are alternatives reported by the assessment result; choose a compatible supported release and verify the upgrade against the project before applying it.

| CVE | Severity | Finding | Advisory | Fixed versions reported |
| --- | --- | --- | --- | --- |
| CVE-2026-54512 | High | PolymorphicTypeValidator bypass via generic type parameters may allow arbitrary class instantiation. | [GHSA-j3rv-43j4-c7qm](https://github.com/advisories/GHSA-j3rv-43j4-c7qm) | `com.fasterxml.jackson.core:jackson-databind` 2.18.8+, 2.21.4+, or 3.1.4+; `tools.jackson.core:jackson-databind` 3.1.4+ |
| CVE-2026-54513 | High | Array subtype allowlist bypass in `BasicPolymorphicTypeValidator.allowIfSubTypeIsArray`. | [GHSA-rmj7-2vxq-3g9f](https://github.com/advisories/GHSA-rmj7-2vxq-3g9f) | `com.fasterxml.jackson.core:jackson-databind` 2.18.8+, 2.21.4+, or 3.1.4+; `tools.jackson.core:jackson-databind` 3.1.4+ |
| CVE-2026-54514 | Medium | Eager DNS resolution during `InetSocketAddress` deserialization (SSRF). | [GHSA-hgj6-7826-r7m5](https://github.com/advisories/GHSA-hgj6-7826-r7m5) | `com.fasterxml.jackson.core:jackson-databind` 2.18.8+ or 2.21.4+; `tools.jackson.core:jackson-databind` 3.1.4+ |
| CVE-2026-54515 | Medium | Case-insensitive deserialization bypasses per-property `@JsonIgnoreProperties`. | [GHSA-5jmj-h7xm-6q6v](https://github.com/advisories/GHSA-5jmj-h7xm-6q6v) | `com.fasterxml.jackson.core:jackson-databind` 2.18.9+, 2.21.5+, 2.22.1+, or 3.1.4+; `tools.jackson.core:jackson-databind` 3.1.4+ |
| CVE-2026-59888 | Medium | `@JsonIgnore` on a record property can be bypassed with a `PropertyNamingStrategy`. | [GHSA-3pjw-73gf-8qr5](https://github.com/advisories/GHSA-3pjw-73gf-8qr5) | `com.fasterxml.jackson.core:jackson-databind` 2.18.8+ or 2.21.4+; `tools.jackson.core:jackson-databind` 3.1.4+ |
| CVE-2026-59889 | Medium | `@JsonView` bypassed for `@JsonUnwrapped` container properties on deserialization. | [GHSA-5gvw-p9qm-jgwh](https://github.com/advisories/GHSA-5gvw-p9qm-jgwh) | `com.fasterxml.jackson.core:jackson-databind` 2.18.9+, 2.21.5+, or 2.22.1+; `tools.jackson.core:jackson-databind` 3.1.5+ or 3.2.1+ |
| CVE-2026-77310 | Medium | Incomplete fix for CVE-2026-54514: eager DNS resolution remains in `InetAddress` deserialization. | [GHSA-vvgp-rfg2-7rr6](https://github.com/advisories/GHSA-vvgp-rfg2-7rr6) | `com.fasterxml.jackson.core:jackson-databind` 2.18.9+, 2.21.5+, or 2.22.1+; `tools.jackson.core:jackson-databind` 3.1.5+ or 3.2.1+ |
| CVE-2026-19032 | Medium | Path deserialization lacks a scheme allowlist for `FileSystemProvider` resolution. | [GHSA-wjgm-6hv5-3cvf](https://github.com/advisories/GHSA-wjgm-6hv5-3cvf) | `com.fasterxml.jackson.core:jackson-databind` 2.18.10+, 2.21.6+, or 2.22.2+; `tools.jackson.core:jackson-databind` 3.1.6+ or 3.2.2+ |
| CVE-2026-68497 | High | Unbounded number parsing in `Duration`/`XMLGregorianCalendar` can cause denial of service. | [GHSA-q4xh-88c3-wmh7](https://github.com/advisories/GHSA-q4xh-88c3-wmh7) | `com.fasterxml.jackson.core:jackson-databind` 2.18.10+, 2.21.6+, or 2.22.2+; `tools.jackson.core:jackson-databind` 3.1.6+ or 3.2.2+ |
| CVE-2026-83557 | Medium | `Comparable` is missing from the unsafe base types in `DefaultBaseTypeLimitingValidator`. | [GHSA-gx83-3vf8-gh7j](https://github.com/advisories/GHSA-gx83-3vf8-gh7j) | `com.fasterxml.jackson.core:jackson-databind` 2.18.10+, 2.21.6+, or 2.22.2+; `tools.jackson.core:jackson-databind` 3.1.6+ or 3.2.2+ |
| CVE-2026-91776 | High | Jackson Databind retains every unknown raw type ID. | [GHSA-wv8q-qhhj-9h54](https://github.com/advisories/GHSA-wv8q-qhhj-9h54) | `com.fasterxml.jackson.core:jackson-databind` 2.18.11+, 2.21.7+, or 2.22.3+; `tools.jackson.core:jackson-databind` 3.1.7+ or 3.2.3+ |
| CVE-2026-91777 | High | Quadratic forward-reference completion in Jackson Databind. | [GHSA-cxp5-3px4-pw24](https://github.com/advisories/GHSA-cxp5-3px4-pw24) | `com.fasterxml.jackson.core:jackson-databind` 2.18.11+, 2.21.7+, or 2.22.3+; `tools.jackson.core:jackson-databind` 3.1.7+ or 3.2.3+ |

## npm CVE findings

The follow-up scan matched 23 advisories to versions in the lockfile. [`npm-direct-cve-assessment.json`](npm-direct-cve-assessment.json) records the affected declaration lines, vulnerable ranges, and first patched versions from the advisories. For most Angular findings the matched range has no patched version listed; other advisory ranges may list patched versions in later Angular releases. Check compatibility and the current advisory before changing versions.

| Advisory | Severity | Affected direct dependencies | Finding |
| --- | --- | --- | --- |
| [CVE-2026-111753](https://github.com/advisories/GHSA-jfgx-762w-99vr) | Medium | `@angular/common@13.2.2` | XSRF token leakage via URL parsing discrepancy; incomplete fix for CVE-2025-66035. |
| [CVE-2026-111752](https://github.com/advisories/GHSA-62vg-58rm-qff7) | High | `@angular/router@13.2.2` | Denial of service via unmatched empty-path outlet route matching in server-side rendering. |
| [CVE-2026-101896](https://github.com/advisories/GHSA-ff3f-86qr-9cv3) | High | `@angular/router@13.2.2` | Server-side rendering denial of service via numeric URL matrix parameters. |
| [CVE-2026-88059](https://github.com/advisories/GHSA-p297-fm68-3q8c) | Medium | `@angular/common@13.2.2` | `HttpTransferCache` information leak when using `withRequestsMadeViaParent`. |
| [CVE-2026-88057](https://github.com/advisories/GHSA-hh8m-fm6v-7cvg) | Medium | `@angular/core@13.2.2`, `@angular/compiler@13.2.2` | Sanitization bypass via directive host bindings on concrete host elements. |
| [CVE-2026-69151](https://github.com/advisories/GHSA-jj27-h5hq-8x99) | High | `@angular/compiler@13.2.2`, `@angular/core@13.2.2` | Angular i18n cross-site scripting via event-handler attributes. |
| [CVE-2026-68945](https://github.com/advisories/GHSA-jhpw-976m-542j) | High | `@angular/common@13.2.2` | `HttpTransferCache` cache-key ambiguity can lead to cross-request response reuse and state poisoning. |
| [CVE-2026-54264](https://github.com/advisories/GHSA-qxh6-94w6-9r5p) | High | `@angular/service-worker@13.2.2` | Sensitive header leakage on cross-origin redirects in Angular Service Worker. |
| [CVE-2026-54268](https://github.com/advisories/GHSA-48r7-hpm6-gfxm) | High | `@angular/common@13.2.2` | Out-of-memory denial of service in date formatting. |
| [CVE-2026-54266](https://github.com/advisories/GHSA-39pv-4j6c-2g6v) | High | `@angular/common@13.2.2` | Weak `HttpTransferCache` key hashing can lead to cross-request data leakage and state poisoning. |
| [CVE-2026-54265](https://github.com/advisories/GHSA-58w9-8g37-x9v5) | Medium | `@angular/compiler@13.2.2` | Two-way property binding sanitization bypass. |
| [CVE-2026-50557](https://github.com/advisories/GHSA-f3m7-gqxr-g87x) | Medium | `@angular/core@13.2.2`, `@angular/compiler@13.2.2` | Template and attribute namespace sanitization bypass. |
| [CVE-2026-50184](https://github.com/advisories/GHSA-95qp-cmmw-mgqv) | Medium | `@angular/service-worker@13.2.2` | Request credential and cache-policy stripping. |
| [CVE-2026-50171](https://github.com/advisories/GHSA-p3vc-36g9-x9gr) | High | `@angular/common@13.2.2` | Out-of-memory denial of service in number formatting. |
| [CVE-2026-50170](https://github.com/advisories/GHSA-q6f4-qqrg-jv6x) | High | `@angular/common@13.2.2` | Information leak via default caching of credentialed requests in `HttpTransferCache`. |
| [CVE-2026-52725](https://github.com/advisories/GHSA-692r-grfm-v8x7) | Medium | `@angular/core@13.2.2` | Template and dynamic-component namespace bypass leading to cross-site scripting. |
| [CVE-2026-50169](https://github.com/advisories/GHSA-gv2q-mqqv-365m) | Medium | `@angular/service-worker@13.2.2` | Service worker policy bypass and credential stripping. |
| [CVE-2026-54267](https://github.com/advisories/GHSA-rgjc-h3x7-9mwg) | High | `@angular/core@13.2.2` | Client hydration DOM clobbering and response-cache poisoning. |
| [CVE-2026-27970](https://github.com/advisories/GHSA-prjf-86w9-mfqv) | High | `@angular/core@13.2.2` | Angular i18n cross-site scripting. |
| [CVE-2026-22610](https://github.com/advisories/GHSA-jrmj-c5cx-3cw6) | High | `@angular/compiler@13.2.2`, `@angular/core@13.2.2` | Cross-site scripting via unsanitized SVG script attributes. |
| [CVE-2025-66412](https://github.com/advisories/GHSA-v4hv-rgfq-gp49) | High | `@angular/compiler@13.2.2` | Stored cross-site scripting via SVG animation, SVG URL and MathML attributes. |
| [CVE-2025-66035](https://github.com/advisories/GHSA-58c5-g7wp-6w37) | High | `@angular/common@13.2.2` | XSRF token leakage via protocol-relative URLs in Angular HTTP Client. The matched advisory range lists 19.2.16 as its first patched version. |
| [CVE-2021-23495](https://github.com/advisories/GHSA-rc3x-jf5g-xvc5) | Medium | `karma@6.3.15` (development dependency) | Open redirect; the matched advisory range lists 6.3.16 as its first patched version. |

## CWE findings

### Findings

#### CWE-681 — Incorrect Conversion between Numeric Types

`DaHeaderComponent.submit()` in `da-frontend-ng/src/app/da-header/da-header.component.ts` (lines 196–199) converts a textual filter value with unary `+` when the field type is `long`. JavaScript `Number` cannot exactly represent BSON 64-bit integers outside ±9,007,199,254,740,991, so filtering for such a value can send a rounded number and select a different value. **Precondition:** a `long` field contains a value outside that safe-integer range and the user filters for it.

#### CWE-682 — Incorrect Calculation

The data subscription in `da-frontend-ng/src/app/da-footer/da-footer.component.ts` (line 34) uses `Math.round(querySize / pageSize)` to calculate page count. For 51 results and a page size of 50, it returns one page; `setPaging()` (lines 44–47) then clamps page 2 to page 1, making the final record unreachable through pagination. **Precondition:** the result count is not an exact multiple of the page size and the fractional quotient rounds down.

#### CWE-732 — Incorrect Permission Assignment for Critical Resource

`docker-compose.yml` (line 10) enables `dataape.write.enabled=true`. `DataApeServer.connect()` in `da-server-ng/src/main/java/com/isoplane/dataape/ng/DataApeServer.java` (lines 194–197) returns a write token to a connected session. `authorizeWrite()` (lines 271–285) checks the configured Origin and session CSRF token but not an authenticated user or role; `da-server-ng/README.md` (line 7) states application authentication is not implemented. **Preconditions:** this Compose service is running and reachable, and a client can establish a session using an allowed MongoDB URI whose credentials permit writes.

#### CWE-778 — Insufficient Logging

`DataApeServer.disconnect()` in `da-server-ng/src/main/java/com/isoplane/dataape/ng/DataApeServer.java` (lines 216–218) returns 403 for a failed disconnect authorization without recording the event. `authorizeWrite()` (lines 280–285) also returns 403 for failed write authorization without logging the security-critical attempt.

#### CWE-99 — Improper Control of Resource Identifiers

`DataApeServer` registers `GET /tables/{database}` and forwards the caller-controlled path parameter to `MongoDriver.getTables()` (`da-server-ng/src/main/java/com/isoplane/dataape/ng/DataApeServer.java`, lines 103–105). `getTables()` passes it to `client.getDatabase(database)` without restricting it to the database selected in the session's connection URI (`da-server-ng/src/main/java/com/isoplane/dataape/ng/MongoDriver.java`, lines 166–172). The `/data` and `/document` routes likewise accept caller-controlled database/table identifiers (`DataApeServer.java`, lines 107–120). **Precondition:** the application is reachable and the session's MongoDB credentials grant access to databases beyond the URI-selected database; MongoDB privileges and the configured allowed-host list otherwise bound access.

### Complete CWE inventory

`NOT_FOUND` means the rule was reviewed against the workspace and no matching weakness was found in the assessed code/configuration.

#### Code Quality — 16 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-130 | Improper Handling of Length Parameter Inconsistency | NOT_FOUND |
| CWE-456 | Missing Initialization of a Variable | NOT_FOUND |
| CWE-457 | Use of Uninitialized Variable | NOT_FOUND |
| CWE-477 | Use of Obsolete Function | NOT_FOUND |
| CWE-570 | Expression is Always False | NOT_FOUND |
| CWE-571 | Expression is Always True | NOT_FOUND |
| CWE-606 | Unchecked Input for Loop Condition | NOT_FOUND |
| CWE-665 | Improper Initialization | NOT_FOUND |
| CWE-681 | Incorrect Conversion between Numeric Types | FOUND |
| CWE-682 | Incorrect Calculation | FOUND |
| CWE-772 | Missing Release of Resource after Effective Lifetime | NOT_FOUND |
| CWE-775 | Missing Release of File Descriptor or Handle after Effective Lifetime | NOT_FOUND |
| CWE-783 | Operator Precedence Logic Error | NOT_FOUND |
| CWE-789 | Memory Allocation with Excessive Size Value | NOT_FOUND |
| CWE-835 | Loop with Unreachable Exit Condition ('Infinite Loop') | NOT_FOUND |
| CWE-1057 | Data Access Operations Outside of Expected Data Manager Component | NOT_FOUND |

#### Concurrency & Synchronization — 6 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-543 | Use of Singleton Pattern Without Synchronization in a Multithreaded Context | NOT_FOUND |
| CWE-567 | Unsynchronized Access to Shared Data in a Multithreaded Context | NOT_FOUND |
| CWE-662 | Improper Synchronization | NOT_FOUND |
| CWE-667 | Improper Locking | NOT_FOUND |
| CWE-820 | Missing Synchronization | NOT_FOUND |
| CWE-821 | Incorrect Synchronization | NOT_FOUND |

#### Credentials & Secrets — 5 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-259 | Use of Hard-coded Password | NOT_FOUND |
| CWE-321 | Use of Hard-coded Cryptographic Key | NOT_FOUND |
| CWE-732 | Incorrect Permission Assignment for Critical Resource | FOUND |
| CWE-778 | Insufficient Logging | FOUND |
| CWE-798 | Use of Hard-coded Credentials | NOT_FOUND |

#### File & Path Security — 5 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-22 | Improper Limitation of a Pathname to a Restricted Directory ('Path Traversal') | NOT_FOUND |
| CWE-23 | Relative Path Traversal | NOT_FOUND |
| CWE-36 | Absolute Path Traversal | NOT_FOUND |
| CWE-434 | Unrestricted Upload of File with Dangerous Type | NOT_FOUND |
| CWE-611 | Improper Restriction of XML External Entity Reference | NOT_FOUND |

#### Injection Attacks — 12 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-77 | Improper Neutralization of Special Elements used in a Command ('Command Injection') | NOT_FOUND |
| CWE-78 | Improper Neutralization of Special Elements used in an OS Command ('OS Command Injection') | NOT_FOUND |
| CWE-79 | Improper Neutralization of Input During Web Page Generation ('Cross-site Scripting') | NOT_FOUND |
| CWE-88 | Improper Neutralization of Argument Delimiters in a Command ('Argument Injection') | NOT_FOUND |
| CWE-89 | Improper Neutralization of Special Elements used in an SQL Command ('SQL Injection') | NOT_FOUND |
| CWE-90 | Improper Neutralization of Special Elements used in an LDAP Query ('LDAP Injection') | NOT_FOUND |
| CWE-91 | XML Injection (aka Blind XPath Injection) | NOT_FOUND |
| CWE-99 | Improper Control of Resource Identifiers ('Resource Injection') | FOUND |
| CWE-502 | Deserialization of Untrusted Data | NOT_FOUND |
| CWE-564 | SQL Injection: Hibernate | NOT_FOUND |
| CWE-643 | Improper Neutralization of Data within XPath Expressions ('XPath Injection') | NOT_FOUND |
| CWE-652 | Improper Neutralization of Data within XQuery Expressions ('XQuery Injection') | NOT_FOUND |

#### Memory Safety — 15 rules

| CWE | Rule | Result |
| --- | --- | --- |
| CWE-119 | Improper Restriction of Operations within the Bounds of a Memory Buffer | NOT_FOUND |
| CWE-120 | Buffer Copy without Checking Size of Input ('Classic Buffer Overflow') | NOT_FOUND |
| CWE-123 | Write-what-where Condition | NOT_FOUND |
| CWE-125 | Out-of-bounds Read | NOT_FOUND |
| CWE-415 | Double Free | NOT_FOUND |
| CWE-416 | Use After Free | NOT_FOUND |
| CWE-672 | Operation on a Resource after Expiration or Release | NOT_FOUND |
| CWE-786 | Access of Memory Location Before Start of Buffer | NOT_FOUND |
| CWE-787 | Out-of-bounds Write | NOT_FOUND |
| CWE-788 | Access of Memory Location After End of Buffer | NOT_FOUND |
| CWE-805 | Buffer Access with Incorrect Length Value | NOT_FOUND |
| CWE-822 | Untrusted Pointer Dereference | NOT_FOUND |
| CWE-823 | Use of Out-of-range Pointer Offset | NOT_FOUND |
| CWE-824 | Access of Uninitialized Pointer | NOT_FOUND |
| CWE-825 | Expired Pointer Dereference | NOT_FOUND |

## Assessment artifacts

The source assessment artifacts remain available under `.github/modernize/assessment/reports/report-20261208081546/security/`:

- [CVE results](../.github/modernize/assessment/reports/report-20261208081546/security/cve_assessment_result.json)
- [Follow-up npm direct dependency CVE results](npm-direct-cve-assessment.json)
- [Code Quality checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/code-quality.json)
- [Concurrency & Synchronization checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/concurrency-synchronization.json)
- [Credentials & Secrets checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/credentials-secrets.json)
- [File & Path Security checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/file-path-security.json)
- [Injection Attacks checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/injection-attacks.json)
- [Memory Safety checklist](../.github/modernize/assessment/reports/report-20261208081546/security/cweChecklist/memory-safety.json)
