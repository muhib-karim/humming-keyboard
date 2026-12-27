# Release and distribution

This runbook applies to `muhib-karim/humming-keyboard`. Keep existing release lanes working and do not enable a new vendor lane before it is verified for this repository.

## Publish all

Use the normal release process to publish stable `vX.Y.Z`. [Release](../.github/workflows/release.yml) builds the platform files, update feeds and `SHA256SUMS.txt`, publishes the GitHub release, then calls [stores](../.github/workflows/stores.yml) for stable tags. Prerelease tags do not enter store fan-out. The store workflow checks the exact public tag and compares relevant asset digests with the release checksum list before considering a credentialed job.

To inspect an existing release, run Actions > **stores**, give the full tag, and leave **Explicitly allow store writes from the default branch** off (`live=false`). Do not retag. Explicit live dispatch from the default branch is for authorized, verified store lanes only. Read the GitHub release and the workflow summary after every run, and confirm external listings separately from checks and submission receipts.

## Where releases are available

| Channel | Status and next action |
| --- | --- |
| GitHub Releases | Live. Source for the app files, signed Android APK and published update feeds. |
| Obtainium | Direct APK update source via GitHub, not a curated catalog listing. The direct link may be generated with `python3 scripts/store_distribution.py obtainium-link`. |
| Homebrew project tap and Scoop project bucket | Live: [Homebrew](https://github.com/muhib-karim/homebrew-humming), [Scoop](https://github.com/muhib-karim/scoop-humming). They have independent scheduled sync; app releases do not require a new token to keep them working. |
| Komi | GitHub discovery, not a verified curated listing. A matching repository record does not confirm a current catalog package. |
| WinGet | [Initial manifest #518453](https://github.com/microsoft/winget-pkgs/pull/518453) is in review, not live. Do not duplicate the request. Enable a future update lane only after initial acceptance and matching authorization. |
| MacUpdate | v3.4.3 submitted for free standard review. Not live and no tag-triggered MacUpdate publisher is configured. |
| Snap, F-Droid and IzzyOnDroid | Not submitted. Snap needs strict confinement and keyboard/audio QA. F-Droid needs an eligible build recipe and source-build validation for native speech dependencies. |
| Google Play and Apple App Store | Not enabled under the current no-paid-enrollment policy. The existing unsigned IPA is for sideloading, not publication to Apple's store. |
| Other vendor stores | Not live by implication. Confirm policy, account and real artifact before enabling anything. |

## Repository secrets

| Name in `stores.yml` | Scope |
| --- | --- |
| `STORE_SYNC_TOKEN` | Optional dispatch for the specific matching project tap and bucket. Leave it unset if their independent sync meets the need. |
| `WINGET_TOKEN` | Future WinGet update PRs after the package is accepted, only from the authorized account with the required narrow permissions. A PR is not publication. |
| `PLAY_SERVICE_ACCOUNT_JSON` | Google Play route; do not configure it while the current enrollment policy excludes the store. |

Use **Settings > Secrets and variables > Actions** for any approved secret issued for this repo. Never put values in Git, workflow inputs or logs; never reuse credentials from another repo. `PLAY_TRACK` is a repository variable for an already authorized Play setup, not a credential or authorization. Report missing credentials as unconfigured, not as successful publication.

Local feed and distribution checks: `python3 -m unittest scripts/test_store_distribution.py`.
