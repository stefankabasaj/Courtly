# Security

Courtly is a development-stage reservation API. It uses simulated payments and local email delivery. Do not expose the local Compose stack or use real customer data until deployment and dependency checks pass.

## Reporting a vulnerability

Please use GitHub's private vulnerability reporting if it is available for this repository. Otherwise contact the maintainer privately using the contact details on the GitHub profile. Include the affected revision, a description and a minimal reproduction using synthetic data. Do not post secrets or private customer data in issues.

## Current dependency status

The [OSV scan](https://github.com/stefankabasaj/Courtly/actions/runs/48442589953) after the dependency patches reported three advisories affecting Spring Framework 6.2.19:

- [CVE-2026-47884](https://spring.io/security/cve-2026-47884/)
- [CVE-2026-47890](https://spring.io/security/cve-2026-47890/)
- [CVE-2026-59281](https://github.com/advisories/GHSA-549f-4rpc-3rw9)

These concern particular view-rendering, event-stream and escaped-error use cases. The scanner identifies affected dependency versions; it does not establish exploitability of the application. The reviewed REST exception handler returns structured errors. A complete reachability review is still required.

Spring lists 6.2.20 as an enterprise-support fix and 7.0.9 as an open-source fix. The open-source upgrade requires migrating the Spring Boot stack as a whole. Do not override individual Spring modules to 7.x while retaining Boot 3.5.

The container release workflow remains gated on CI and the security scan. No advisories are suppressed. See [deployment notes](Courtly/docs/deployment.md) before staging.
