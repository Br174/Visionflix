#!/usr/bin/env python3
"""Classify exact Android instrumentation outputs for private LAB218 TV trial only."""
from pathlib import Path
import argparse
import json
import xml.etree.ElementTree as ET

BASE = {'nativePlayerRendersSyntheticVideoWithoutNetwork','repeatedNativePlayerCreationAndReleaseOnAndroid','newPipeEncodingActuallyWorksOnOldAndroid','repeatedPreviewStopRestoresLayout','movieAudioGuardRestoresVolumeOnLocalSourceTransition','tvEngineProfileSwitchPreservesOriginalEndpointAndItalianCatalogue'}
LOCAL = {'localNativePosterExpandsThreeCardsAndRestores','localNativeHomeRowExpandsThreeCardsAndRestores','localNativeFeaturedRendersAndRestores','localNativeUnavailableSourceRestoresPosterWithoutFallback'}
LIVE = {'liveNativePosterExpandsThreeCardsAndRestoresOnFocusChange','liveNativeFeaturedRendersAndRestoresOnFocusChange'}
TRIAL_BRANCH = 'lab/vision-evolution-lab218-tv-native-preview-20261223'

def classify(root, branch, runtime_status, live_required, trial):
    groups = {'baseline': {}, 'local': {}, 'live': {}}
    for path in root.rglob('TEST-*.xml'):
        for case in ET.parse(path).getroot().iter('testcase'):
            name = case.get('name')
            cls = case.get('classname', '')
            group = 'baseline' if 'Lab217TvRuntimeTest' in cls else ('local' if 'Lab218TvLivePreviewTest' in cls and name.startswith('localNative') else 'live' if 'Lab218TvLivePreviewTest' in cls else None)
            if group is None or name in groups[group]:
                raise ValueError(f'Unexpected or duplicate Android test: {cls}.{name}')
            if case.find('error') is not None or case.find('skipped') is not None:
                raise ValueError(f'Android test incomplete: {name}')
            failure = case.find('failure')
            groups[group][name] = failure is None
    if set(groups['baseline']) != BASE or not all(groups['baseline'].values()):
        raise ValueError(f'Baseline incomplete/failed: {groups["baseline"]}')
    if set(groups['local']) != LOCAL or not all(groups['local'].values()):
        raise ValueError(f'Local preview incomplete/failed: {groups["local"]}')
    if set(groups['live']) != (LIVE if live_required else set()):
        raise ValueError(f'Live evidence missing/unexpected: {groups["live"]}')
    failures = [name for name, passed in groups['live'].items() if not passed]
    if not failures:
        if runtime_status != 0:
            raise ValueError('Instrumentation command failed with no recorded assertion failure')
        return {'result': 'LIVE_PASS' if live_required else 'LOCAL_PASS', 'trial_only': bool(trial), 'groups': groups}
    if not (trial and branch == TRIAL_BRANCH and live_required and runtime_status == 1):
        raise ValueError(f'Live media gate failed: {failures}')
    for name in failures:
        matches = list(root.rglob(f'logcat-*Lab218TvLivePreviewTest-{name}.txt'))
        if len(matches) != 1:
            raise ValueError(f'Missing exact per-test log: {name}')
        log = matches[0].read_text(errors='replace')
        if 'VisionNativePreview: resolve: SignInConfirmNotBotException' not in log or 'VisionNativePreview: Native preparation returned no playable stream' not in log:
            raise ValueError(f'Failure not proven to be provider refusal: {name}')
    return {'result': 'ONLINE_BLOCKED_PROVIDER_REFUSAL', 'trial_only': True, 'groups': groups}

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--branch', required=True)
    parser.add_argument('--runtime-status', type=int, required=True)
    parser.add_argument('--live-required', action='store_true')
    parser.add_argument('--trial', action='store_true')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    result = classify(args.root, args.branch, args.runtime_status, args.live_required, args.trial)
    args.output.write_text(json.dumps(result, indent=2) + '\n')
    print(f'LAB217_ANDROID28_RUNTIME_PASS={len(BASE)}')
    print('LAB218_LOCAL_NATIVE_PREVIEW_PASS=4')
    print('LAB218_ONLINE_MEDIA_STATUS=' + result['result'])
    if result['result'] == 'LIVE_PASS':
        print('LAB218_REAL_NATIVE_PREVIEW_PASS=2')
    print('LAB218_PRIVATE_DEVICE_TRIAL_ONLY=' + str(result['trial_only']).lower())
