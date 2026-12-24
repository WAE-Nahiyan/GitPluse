# GitDeck

Native Android app (**Kotlin + Jetpack Compose**) for managing GitHub repositories, monitoring GitHub Actions CI runs, inspecting job logs, and downloading APK artifacts directly on your phone — featuring a **Liquid Glass Dark** UI and tactile `LiquidPillButton` system.

## Required Personal Access Token (PAT) Scopes

### Classic PAT
- `repo` — repositories, branches, file contents, Actions runs/artifacts, and creating repos
- `workflow` — list and trigger `workflow_dispatch` runs and modify workflow files
- `delete_repo` — permanently delete repositories (required by `DELETE /repos/{owner}/{repo}`)

### Fine-Grained PAT
- **Actions**: Read and write
- **Contents**: Read and write
- **Administration**: Read and write (required for creating and deleting repositories)
- **Metadata**: Read (mandatory)

## Security Design
- PAT is stored exclusively inside `EncryptedSharedPreferences` (`AES256_SIV` keys / `AES256_GCM` values) and excluded from Android cloud backup & device transfer.
- Tokens are always sent via the `Authorization: Bearer` header to `api.github.com` only.
- When downloading artifact ZIPs or raw job logs, redirects (`302`/`307`) to signed S3/blob hosts are followed manually with `followRedirects = false` so the `Authorization` header is **never** forwarded to third-party hosts.
- `TokenRedactor` strips tokens and auth headers from error messages and logs.
- Destructive actions (delete artifact(s), delete run, delete file, delete repo by typing exact repo name) require explicit confirmation.

## APK Artifact Download Pipeline
1. Stream `GET /repos/{owner}/{repo}/actions/artifacts/{id}/zip` to `cacheDir/artifact_dl/<id>.zip` with a live liquid progress pill and cancel support.
2. Safely extract to `cacheDir/artifact_extract/<id>/` with zip-slip protection (rejecting `..`, leading `/`, `\`, drive letters, canonical path escape), entry-count cap (`250`), and total byte cap (`600 MB`).
3. Recursively locate `.apk` files (shows a chooser if multiple APKs are inside the archive; shows a clear error and cleans up if none).
4. Save APK via `MediaStore.Downloads` with `IS_PENDING` (`1` → write → `0`, deleting the row on any failure) on API 29+, or SAF `CreateDocument` on API 24–28. Zero broad storage permissions are declared.
5. Delete temporary ZIP and extraction staging directories in a `finally` block.
6. Floating pill snackbar offers an optional **Open** action using `FileProvider`.

## Manual Test Checklist
- [ ] Auth: invalid token shows 401 error; valid token connects and displays `@login`
- [ ] Repos: list, search, visibility filter, manual `owner/repo`, create repo, delete repo (type repo name)
- [ ] Files: breadcrumb navigation, view decoded file, create/edit/delete text file
- [ ] CI Runs: list, branch/status filter, auto-refresh while running, stops polling on pause
- [ ] Jobs & Logs: expand steps, view raw log, share log via `FileProvider`, re-run failed, cancel, delete
- [ ] Artifacts: filter by name/expiry/age, long-press multi-select, Select All, batch delete, older-than-N-days rule
- [ ] APK Download: progress pill, cancel cleanup, extract nested APK, delete ZIP, open APK intent
- [ ] Settings: replace/clear PAT, rate limit meter, default repo, refresh interval, clear offline cache

## Smart Polling Checklist (On-Demand Only)
- [ ] Navigate away from Runs/Job Detail during an `in_progress` run → no further polling requests (verify in debug Logcat tag `GitDeckPolling`)
- [ ] Return to Runs/Job Detail while run is still active → polling resumes automatically at 5s interval
- [ ] Background the app (`ON_PAUSE` / `ON_STOP`) → polling stops immediately; resumes on foreground if still active
- [ ] Wait for all visible runs/jobs to complete → polling stops immediately
- [ ] Pull to refresh manually → performs immediate fetch (without `If-None-Match`) and resets the 5s timer
- [ ] Disable "Auto-refresh active CI runs" in Settings → zero polling even while runs are `in_progress`
- [ ] Open Repos, Artifacts, File Browser, or Settings → zero polling occurs
- [ ] Unchanged poll responses return HTTP `304 Not Modified` via `If-None-Match` ETag header without consuming rate limit

## Animation Checklist
- [ ] `LiquidPillButton` scales smoothly to `0.95` on press with spring physics (`dampingRatio 0.55`, `stiffness 500`)
- [ ] Primary/selected/loading pills animate a lightweight gradient shimmer with zero heavy blurs
- [ ] Screen crossfades, floating snackbar slides, and spring dialog entrances stay smooth at 60fps

## Known GitHub API Limitations
- `workflow_dispatch` inputs cannot be introspected directly from a dedicated REST endpoint; GitDeck fetches and parses the workflow YAML (supports standard `string`, `boolean`, and `choice` inputs, defaults, descriptions, and required flags, with fallback custom key/value inputs for complex YAML features).
- Raw job logs may be large; GitDeck caps the in-memory preview (`180 KB`, `120 KB` for inline step previews) and warns when truncated.
- Expired artifacts (`410 Gone`) cannot be downloaded from GitHub Actions.
- GitHub REST API does not offer WebSockets for Actions run updates; GitDeck uses strict lifecycle-aware on-demand ETag polling (5s default, automatic backoff when rate limit is low) instead of background workers or WorkManager.
