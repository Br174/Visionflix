#!/usr/bin/env bash
# Permanent LAB test download channel. Old Downloader codes and MADRE remain untouched.
set -euo pipefail
# Sole policy gate for the current authorized TV LAB update family. The LAB number
# and descriptive branch name are not authorization. Historical branches retain
# their own old workflow; this branch and descendants use the versioned opt-in.
policy_gate() {
  test "${GITHUB_REPOSITORY:-}" = "Br174/Visionflix" || return 71
  local approved_ref="${GITHUB_REF_NAME:-}"
  if [[ "$approved_ref" == distribution/vision-evolution-tv-owner ]]; then
    test "${OWNER_DISTRIBUTION:-}" = true || return 71
    jq -e --arg s "$ORIGINAL_SHA" --arg r "$ORIGINAL_RUN" --arg b "$ORIGINAL_BRANCH" --arg a "$APPROVED_WORK_REF" '.schema==1 and .owner_approved_tv_test_only==true and .mobile_public==false and .production==false and .source_sha==$s and .run==$r and .source_branch==$b and .approved_work_ref==$a' .motorlab/TV_OWNER_DELIVERY.json >/dev/null || return 71
    approved_ref="$APPROVED_WORK_REF"
  fi
  [[ "$approved_ref" == lab/* ]] || return 71
  for policy in .motorlab/LAB_AUTOPUBLISH_POLICY.txt .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt; do
    test -f "$policy" || return 71
    grep -Fxq 'TARGET_REPOSITORY=Br174/Visionflix' "$policy" || return 71
    grep -Fxq 'TARGET_NAMESPACE=lab/*' "$policy" || return 71
    grep -Fxq "APPROVED_WORK_REF=$approved_ref" "$policy" || return 71
    grep -Fxq 'DELIVERY_SCOPE=TV_ONLY' "$policy" || return 71
    grep -Fxq 'ACTIVE_FAMILY_REF=motorlab/active-verlezza-vision' "$policy" || return 71
    grep -Fxq 'EXPECTED_TV_LABEL=Vision Evolution' "$policy" || return 71
  done
  grep -Fxq 'AUTO_PUBLISH_VERIFIED_LAB=true' .motorlab/LAB_AUTOPUBLISH_POLICY.txt || return 71
  grep -Fxq 'PROMOTE_MADRE=false' .motorlab/LAB_AUTOPUBLISH_POLICY.txt || return 71
  grep -Fxq 'AUTO_UPDATE_FIXED_LAB_URL=true' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'PROMOTE_MAIN_MADRE_PRODUCTION=false' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'PROTECTED_OLD_CODES=3875230,4768904,3938567' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'PREFERRED_USER_CODE=6920196' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'PREFERRED_USER_CODE_EXPECTED_URL=https://github.com/Br174/Visionflix/releases/download/visionflix-lab-current/Verlezza-Vision-TV.apk' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'REQUIRE_CERT_SHA256=ae10b6198ccb567386af37ad8b92d9ad40aa5bada469b8528811d447fc9612f6' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
  grep -Fxq 'REQUIRE_PACKAGE=com.br174.visionflix.tv.debug' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt || return 71
}
if [[ "${1:-}" == --check-policy ]]; then
  policy_gate
  exit
fi
repo="$GITHUB_REPOSITORY"; run_id="$GITHUB_RUN_ID"; dir="$SOURCE_DIR"; branch="$GITHUB_REF_NAME"
channel="visionflix-lab-current"; asset="Verlezza-Vision-TV.apk"
url="https://github.com/$repo/releases/download/$channel/$asset"
cert="ae10b6198ccb567386af37ad8b92d9ad40aa5bada469b8528811d447fc9612f6"
test "$repo" = "Br174/Visionflix"
policy_gate
expected_label="Vision Evolution"
# Recheck active family and exact live source before publishing.
node scripts/motorlab-active-guard.mjs
test "$(gh api "repos/$repo/git/ref/heads/$branch" --jq .object.sha)" = "$GITHUB_SHA"
source_sha="$GITHUB_SHA"; source_branch="$branch"
if [[ "$branch" == distribution/vision-evolution-tv-owner ]]; then
  test "$(gh api "repos/$repo/git/ref/heads/$APPROVED_WORK_REF" --jq .object.sha)" = "$APPROVED_WORK_HEAD"
  test "$(gh api "repos/$repo/git/ref/heads/$ORIGINAL_BRANCH" --jq .object.sha)" = "$ORIGINAL_SHA"
  test "$(gh api "repos/$repo/compare/$APPROVED_WORK_HEAD...$ORIGINAL_SHA" --jq .status)" = ahead
  source_sha="$ORIGINAL_SHA"; source_branch="$ORIGINAL_BRANCH"; run_id="$ORIGINAL_RUN"
fi
grep -Fxq "AUTO_UPDATE_FIXED_LAB_URL=true" .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt
grep -Fxq "PROMOTE_MAIN_MADRE_PRODUCTION=false" .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt
grep -Fxq "PROTECTED_OLD_CODES=3875230,4768904,3938567" .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt
for file in "$asset" "Verlezza-Vision-Mobile.apk" "LAB-APK-SHA256SUMS.txt" "apk-info.txt" "signature-info.txt" "signing-mode.txt"; do
  test -s "$dir/$file" || { echo "::error::Missing verified artifact $file"; exit 72; }
done
(cd "$dir" && sha256sum --status -c LAB-APK-SHA256SUMS.txt)
grep -Fq "$cert" "$dir/signature-info.txt"
grep -Fq "permanent-v1" "$dir/signing-mode.txt"
grep -Fq "package: name='com.br174.visionflix.tv.debug'" "$dir/apk-info.txt"
grep -Fq "application-label:'$expected_label'" "$dir/apk-info.txt"
code="$(grep -oE "versionCode='[0-9]+'" "$dir/apk-info.txt" | sed -n '1p' | cut -d"'" -f2)"
[[ "$code" =~ ^[0-9]+$ ]] || { echo "::error::Invalid TV versionCode"; exit 73; }
expected="$(sha256sum "$dir/$asset" | awk '{print $1}')"
immutable="visionflix-lab-ci-$run_id"
body="$(gh release view "$immutable" -R "$repo" --json body,isDraft,isPrerelease --jq '. | select(.isDraft == false and .isPrerelease == true) | .body')"
grep -Fq "Source commit: $source_sha." <<< "$body" || { echo "::error::Source prerelease provenance mismatch"; exit 74; }
mkdir -p "$RUNNER_TEMP/immutable"
gh release download "$immutable" -R "$repo" -p "$asset" -D "$RUNNER_TEMP/immutable"
test "$(sha256sum "$RUNNER_TEMP/immutable/$asset" | awk '{print $1}')" = "$expected" || { echo "::error::Source prerelease checksum mismatch"; exit 75; }
notes="$RUNNER_TEMP/lab-current-notes.txt"
cat > "$notes" <<EOF
Verlezza Vision TV LAB channel. TEST ONLY, not MADRE or production.
VERSION_CODE=$code
VERIFIED_TV_SHA256=$expected
SOURCE_BRANCH=$source_branch
SOURCE_COMMIT=$source_sha
VERIFIED_RUN=https://github.com/$repo/actions/runs/$run_id
IMMUTABLE_SOURCE=https://github.com/$repo/releases/tag/$immutable
SIGNING_CERT_SHA256=$cert
PERMANENT_URL=$url
MUTABLE_TEST_CHANNEL=true
HISTORIC_DOWNLOADER_CODES_UNCHANGED=3875230,4768904,3938567
EOF
old_id=""; incoming_id=""
if ! gh release view "$channel" -R "$repo" >/dev/null 2>&1; then
  gh release create "$channel" "$dir/$asset" -R "$repo" --target main --title "Verlezza Vision LAB fixed channel ($code)" --notes-file "$notes" --prerelease --latest=false
else
  old_notes="$(gh release view "$channel" -R "$repo" --json body,isDraft,isPrerelease --jq '. | select(.isDraft == false and .isPrerelease == true) | .body')"
  old_code="$(sed -n 's/^VERSION_CODE=//p' <<< "$old_notes" | sed -n '1p')"
  [[ "$old_code" =~ ^[0-9]+$ ]] || { echo "::error::Existing channel not recognized, refusing overwrite"; exit 76; }
  if (( code < old_code )); then
    echo "[LAST_GOOD] Stable code $old_code is newer, preserving"
    echo "updated=false" >> "$GITHUB_OUTPUT"
    exit 0
  fi
  if (( code == old_code )); then
    # Retrying the same verified release must not replace it or fail on version.
    curl --fail --location --retry 2 --max-time 120 --silent --show-error "$url" --output "$RUNNER_TEMP/verified-current.apk"
    test "$(sha256sum "$RUNNER_TEMP/verified-current.apk" | awk '{print $1}')" = "$expected" || { echo "::error::Existing equal-version APK has a different checksum"; exit 76; }
    echo "updated=true" >> "$GITHUB_OUTPUT"
    echo "[VERIFIED_FIXED_LAB_IDEMPOTENT] code=$code sha256=$expected"
    exit 0
  fi
  release_id="$(gh api "repos/$repo/releases/tags/$channel" --jq .id)"
  old_id="$(gh api --paginate "repos/$repo/releases/$release_id/assets?per_page=100" --jq '.[] | select(.name == "Verlezza-Vision-TV.apk") | .id' | sed -n '1p')"
  if [[ ! "$old_id" =~ ^[0-9]+$ ]]; then
    # Restore the missing canonical asset from this checksum-verified immutable build.
    # Do not delete or replace any existing downloadable APK.
    echo "[RECOVERY] Missing canonical APK; restoring verified LAB asset"
    # GitHub can report an existing name before its asset appears in the
    # paginated release listing. Never delete or overwrite an unverified asset.
    if ! gh release upload "$channel" "$dir/$asset" -R "$repo"; then
      echo "[RECOVERY] Upload conflicted; checking the canonical asset again"
    fi
    restored_id="$(gh api --paginate "repos/$repo/releases/$release_id/assets?per_page=100" --jq '.[] | select(.name == "Verlezza-Vision-TV.apk") | .id' | sed -n '1p')"
    [[ "$restored_id" =~ ^[0-9]+$ ]] || { echo "::error::Recovery upload unavailable"; exit 77; }
  else
  old_sha="$(sed -n 's/^VERIFIED_TV_SHA256=//p' <<< "$old_notes" | sed -n '1p')"
  [[ "$old_sha" =~ ^[0-9a-f]{64}$ ]] || { echo "::error::Existing channel checksum metadata missing"; exit 76; }
  mkdir -p "$RUNNER_TEMP/last-good"
  gh release download "$channel" -R "$repo" -p "$asset" -D "$RUNNER_TEMP/last-good"
  test "$(sha256sum "$RUNNER_TEMP/last-good/$asset" | awk '{print $1}')" = "$old_sha" || { echo "::error::Last-good APK checksum mismatch; preserving existing channel"; exit 76; }
  incoming="Verlezza-Vision-TV-INCOMING-$run_id-${GITHUB_RUN_ATTEMPT:-1}.apk"
  cp "$dir/$asset" "$RUNNER_TEMP/$incoming"
  gh release upload "$channel" "$RUNNER_TEMP/$incoming" -R "$repo"
  incoming_id="$(gh api --paginate "repos/$repo/releases/$release_id/assets?per_page=100" --jq '.[] | .name + "=" + (.id|tostring)' | awk -F= -v n="$incoming" '$1 == n && !found {print $2; found=1}')"
  [[ "$incoming_id" =~ ^[0-9]+$ ]] || { echo "::error::Staged asset unavailable"; exit 78; }
  mkdir -p "$RUNNER_TEMP/staged"
  gh release download "$channel" -R "$repo" -p "$incoming" -D "$RUNNER_TEMP/staged"
  test "$(sha256sum "$RUNNER_TEMP/staged/$incoming" | awk '{print $1}')" = "$expected" || { echo "::error::Staged asset checksum mismatch"; exit 79; }
  backup="Verlezza-Vision-TV-PREV-$old_code-$run_id.apk"
  gh api -X PATCH "repos/$repo/releases/assets/$old_id" -f name="$backup" --jq .name
  if ! gh api -X PATCH "repos/$repo/releases/assets/$incoming_id" -f name="$asset" --jq .name; then
    gh api -X PATCH "repos/$repo/releases/assets/$old_id" -f name="$asset" --jq .name
    echo "::error::Stable cutover failed; LAST_GOOD restored"; exit 80
  fi
  fi
fi
verified=0
for attempt in 1 2 3 4 5; do
  if curl --fail --location --retry 2 --max-time 120 --silent --show-error "$url" --output "$RUNNER_TEMP/verified-current.apk"; then
    actual="$(sha256sum "$RUNNER_TEMP/verified-current.apk" | awk '{print $1}')"
    if [[ "$actual" == "$expected" ]]; then verified=1; break; fi
  fi
done
if [[ "$verified" != 1 ]]; then
  if [[ -n "$old_id" && -n "$incoming_id" ]]; then
    gh api -X PATCH "repos/$repo/releases/assets/$incoming_id" -f name="Verlezza-Vision-TV-FAILED-$run_id.apk" --jq .name || true
    gh api -X PATCH "repos/$repo/releases/assets/$old_id" -f name="$asset" --jq .name || true
  fi
  echo "::error::Permanent LAB URL checksum invalid; no new code announced"; exit 81
fi
if ! gh release edit "$channel" -R "$repo" --title "Verlezza Vision LAB fixed channel ($code)" --notes-file "$notes" --prerelease --latest=false; then
  if [[ -n "$old_id" && -n "$incoming_id" ]]; then
    gh api -X PATCH "repos/$repo/releases/assets/$incoming_id" -f name="Verlezza-Vision-TV-FAILED-NOTES-$run_id.apk" --jq .name
    gh api -X PATCH "repos/$repo/releases/assets/$old_id" -f name="$asset" --jq .name
  fi
  echo "::error::Channel receipt update failed; preserved or restored previous APK"
  exit 82
fi
echo "updated=true" >> "$GITHUB_OUTPUT"
echo "[VERIFIED_FIXED_LAB] code=$code sha256=$expected url=$url"
{ echo "### VERIFIED permanent LAB Downloader URL"; echo "$url"; echo "versionCode=$code sha256=$expected"; echo "Historic numeric codes unchanged"; } >> "$GITHUB_STEP_SUMMARY"
