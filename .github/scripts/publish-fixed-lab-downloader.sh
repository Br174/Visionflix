#!/usr/bin/env bash
# Permanent LAB test download channel. Old Downloader codes and MADRE remain untouched.
set -euo pipefail
repo="$GITHUB_REPOSITORY"; run_id="$GITHUB_RUN_ID"; dir="$SOURCE_DIR"; branch="$GITHUB_REF_NAME"
channel="visionflix-lab-current"; asset="Verlezza-Vision-TV.apk"
url="https://github.com/$repo/releases/download/$channel/$asset"
cert="ae10b6198ccb567386af37ad8b92d9ad40aa5bada469b8528811d447fc9612f6"
test "$repo" = "Br174/Visionflix"
case "$branch" in
  lab/visionflix-*) expected_label="Verlezza Vision";;
  lab/vision-evolution-lab213-20261222)
    grep -Fxq 'ADDITIONAL_APPROVED_LAB=lab/vision-evolution-lab213-20261222' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt
    grep -Fxq 'ADDITIONAL_APPROVED_LAB=lab/vision-evolution-lab213-20261222' .motorlab/LAB_AUTOPUBLISH_POLICY.txt
    expected_label="Vision Evolution";;
  lab/vision-evolution-lab217-tv-native-crash-20261223)
    grep -Fxq 'ADDITIONAL_APPROVED_LAB=lab/vision-evolution-lab217-tv-native-crash-20261223' .motorlab/LAB_FIXED_DOWNLOADER_POLICY_V1.txt
    grep -Fxq 'LAB217_PUBLISH_TV_ONLY=true' .motorlab/LAB_AUTOPUBLISH_POLICY.txt
    expected_label="Vision Evolution";;
  distribution/vision-evolution-lab218-tv-owner-684-20261224)
    grep -Fxq 'OWNER_FIXED_TV_TEST_ONLY=true' .motorlab/LAB218_FIXED_OWNER_684.txt
    grep -Fxq 'SOURCE_APP_HEAD=cc600bcf9d1e6bee69a6a19c08e57f24ec0f0ac6' .motorlab/LAB218_FIXED_OWNER_684.txt
    grep -Fxq 'ORIGINAL_RUN=51524878899' .motorlab/LAB218_FIXED_OWNER_684.txt
    grep -Fxq 'VERSION_CODE=684' .motorlab/LAB218_FIXED_OWNER_684.txt
    test "$GITHUB_SHA" = "cc600bcf9d1e6bee69a6a19c08e57f24ec0f0ac6"
    test "$run_id" = "51524878899"
    expected_label="Vision Evolution";;
  distribution/vision-evolution-lab218-tv-owner-688-20261226)
    grep -Fxq 'OWNER_FIXED_TV_TEST_ONLY=true' .motorlab/LAB218_FIXED_OWNER_688.txt
    grep -Fxq 'SOURCE_APP_HEAD=e5baeb3be459e72957b1a560a803f5b474f43c49' .motorlab/LAB218_FIXED_OWNER_688.txt
    grep -Fxq 'ORIGINAL_RUN=51796217915' .motorlab/LAB218_FIXED_OWNER_688.txt
    grep -Fxq 'VERSION_CODE=688' .motorlab/LAB218_FIXED_OWNER_688.txt
    test "$GITHUB_SHA" = "e5baeb3be459e72957b1a560a803f5b474f43c49"
    test "$run_id" = "51796217915"
    expected_label="Vision Evolution";;
  *) exit 71;;
esac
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
if [[ "$branch" == "distribution/vision-evolution-lab218-tv-owner-684-20261224" ]]; then test "$code" = 684; fi
if [[ "$branch" == "distribution/vision-evolution-lab218-tv-owner-688-20261226" ]]; then test "$code" = 688; test "$expected" = "66a254295d005b6e8099df6bc7029621f96e00391dc738a77ddc22e8647c05cf"; fi
source_branch="lab/vision-evolution-lab218-preview-quality-20261224"
if [[ "$branch" == "distribution/vision-evolution-lab218-tv-owner-688-20261226" ]]; then source_branch="lab/vision-evolution-lab218-owner-carousel-20261225"; fi
immutable="visionflix-lab-ci-$run_id"
body="$(gh release view "$immutable" -R "$repo" --json body,isDraft,isPrerelease --jq '. | select(.isDraft == false and .isPrerelease == true) | .body')"
grep -Fq "Source commit: $GITHUB_SHA." <<< "$body" || { echo "::error::Source prerelease provenance mismatch"; exit 74; }
mkdir -p "$RUNNER_TEMP/immutable"
gh release download "$immutable" -R "$repo" -p "$asset" -D "$RUNNER_TEMP/immutable"
test "$(sha256sum "$RUNNER_TEMP/immutable/$asset" | awk '{print $1}')" = "$expected" || { echo "::error::Source prerelease checksum mismatch"; exit 75; }
notes="$RUNNER_TEMP/lab-current-notes.txt"
cat > "$notes" <<EOF
Verlezza Vision TV LAB channel. TEST ONLY, not MADRE or production.
VERSION_CODE=$code
VERIFIED_TV_SHA256=$expected
SOURCE_BRANCH=$source_branch
SOURCE_COMMIT=$GITHUB_SHA
VERIFIED_RUN=https://github.com/$repo/actions/runs/$run_id
IMMUTABLE_SOURCE=https://github.com/$repo/releases/tag/$immutable
SIGNING_CERT_SHA256=$cert
PERMANENT_URL=$url
MUTABLE_TEST_CHANNEL=true
OWNER_AUTHORIZED_TV_TEST_ONLY=true; LIVE_PLAYBACK_ACCEPTANCE=PENDING_DEVICE; LOCAL_RUNTIME_PASS; NOT_MADRE_OR_PRODUCTION
HISTORIC_DOWNLOADER_CODES_UNCHANGED=3875230,4768904,3938567
EOF
old_id=""; incoming_id=""
if ! gh release view "$channel" -R "$repo" >/dev/null 2>&1; then
  gh release create "$channel" "$dir/$asset" -R "$repo" --target main --title "Verlezza Vision LAB fixed channel ($code)" --notes-file "$notes" --prerelease --latest=false
else
  old_notes="$(gh release view "$channel" -R "$repo" --json body,isDraft,isPrerelease --jq '. | select(.isDraft == false and .isPrerelease == true) | .body')"
  old_code="$(sed -n 's/^VERSION_CODE=//p' <<< "$old_notes" | sed -n '1p')"
  [[ "$old_code" =~ ^[0-9]+$ ]] || { echo "::error::Existing channel not recognized, refusing overwrite"; exit 76; }
  if (( code <= old_code )); then echo "[LAST_GOOD] Stable code $old_code is newer or equal, preserving"; exit 0; fi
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
gh release edit "$channel" -R "$repo" --title "Verlezza Vision LAB fixed channel ($code)" --notes-file "$notes" --prerelease --latest=false
echo "[VERIFIED_FIXED_LAB] code=$code sha256=$expected url=$url"
{ echo "### VERIFIED permanent LAB Downloader URL"; echo "$url"; echo "versionCode=$code sha256=$expected"; echo "Historic numeric codes unchanged"; } >> "$GITHUB_STEP_SUMMARY"
