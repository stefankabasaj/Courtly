# Security

Courtly is a development-stage reservation API. It uses simulated payments and local email delivery. Do not expose the local Compose stack or use real customer data until deployment and dependency checks pass.

## Reporting a vulnerability

Please use GitHub's private vulnerability reporting if it is available for this repository. Otherwise contact the maintainer privately using the contact details on the GitHub profile. Include the affected revision, a description and a minimal reproduction using synthetic data. Do not post secrets or private customer data in issues.

## Dependency checks

The migration to Spring Boot 4.1.3 and the accompanying dependency patches passed [OSV scanning](https://github.com/stefankabasaj/Courtly/actions/runs/48451804510) and [CI](https://github.com/stefankabasaj/Courtly/actions/runs/48451804356) at revision `2806171`. The scanner reported no issues in the manifests it analyzed. This is a point-in-time dependency check, not a penetration test or a production security certification.

No advisories are suppressed. Container publication requires passing CI and OSV checks. See [deployment notes](Courtly/docs/deployment.md) before staging.
