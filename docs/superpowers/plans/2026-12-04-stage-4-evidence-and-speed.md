# Stage 4: Photo Evidence, then Website Speed

**Spec:** `docs/superpowers/specs/2026-12-04-citizen-reporting-design.md` (section 7). Executed inline; the user asked to proceed without approval stops.

## Global Constraints

- Branch `feature/citizen-reporting` in both repositories. Push nothing. New migrations start at `V35`.
- The user's own backend may be running: build and test into a separate build directory so it is not restarted.
- JPEG or PNG, at most 5 MB each, 3 per submission and 3 per resolution, with a pixel limit.
- Type is decided from content. Images are re-encoded, which removes location and device data.
- Random file names, outside any public folder, served only through a permission check.
- All errors use the `ApiResponse` envelope and 4xx statuses.

## Review Focus

1. A small file that decodes to a huge image: refused from its header, before decoding.
2. A phone photo stored sideways with an orientation tag: upright after metadata is removed.
3. Two uploads racing for the third slot: only one succeeds.
4. Another citizen, or an officer of another ward, asks for a photo: same 404 as unknown.
5. Over 5 MB, empty, text renamed `.jpg`: a clear 4xx, never 500.

## Tasks

### 1. Checking and storing images
`ImageSanitizer.clean(byte[]) -> CleanImage(bytes, contentType, width, height)`; `EvidenceStorage { String save(byte[]); byte[] load(String); void delete(String) }` with `LocalEvidenceStorage` (`civicos.evidence.dir`, default `data/evidence`, git-ignored).
Limits: header dimensions at most 24 megapixels and 10000 per side; output longest side at most 2048; EXIF orientation applied; at most 2 images decoded at once.
Tests: metadata gone, orientation applied, PNG stays PNG, text/GIF/empty/truncated refused, huge header refused, storage refuses path-like keys.

### 2. API
`V35` table `report_evidence`. `POST /api/v1/reports/{trackingId}/evidence` (multipart `photo`), `GET /api/v1/reports/{trackingId}/evidence/{id}`.
Who may add: the reporter while `SUBMITTED` (kind `REPORT`); the assigned officer or an admin while `IN_PROGRESS` (kind `RESOLUTION`). Citizens see `RESOLUTION` photos only once `RESOLVED`.
Each addition appends a `PHOTO_ADDED` history line. The report row is locked while counting. `ReportDetail.evidence` is `[{id, kind, createdAt}]`.
Responses: `nosniff`, `Cache-Control: private, no-store`. Upload rate limit 20 per minute.

### 3. Screens
Photos are scaled to at most 2048 px in the browser before upload. Up to 3 on the report form, added after the report exists; a failed upload can be retried from the report page. Photos load through an authenticated fetch. Officers can add proof while in progress.

### 4. Speed
Measure first. Load report, staff and map code only when opened; load the share-card library only when sharing; show the page without waiting for the backend; compress API responses. Record before and after sizes.

### 5. Documentation and verification
READMEs; note that hosted deployment needs durable file storage. Browser check against temporary services on other ports.
