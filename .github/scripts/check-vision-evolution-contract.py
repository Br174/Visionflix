#!/usr/bin/env python3
# Approved Vision Evolution audio/navigation contract. Inherited by successor LABs.
# Intentionally independent of branch name; a missing feature or JUnit proof fails.
from pathlib import Path
root=Path('app/src/main/java/com/streamflixreborn/streamflix/fragments/search')
tv=(root/'SearchTvFragment.kt').read_text()
ui=(root/'AdvancedSearchUi.kt').read_text()
save=(root/'SearchFilterPersistence.kt').read_text()
vm=(root/'SearchViewModel.kt').read_text()
# Owner restored three TV search audio choices. Source eligibility is independent;
# only Italian mode rejects known foreign audio, original requires explicit edition metadata.
model=(root.parent.parent/'providers'/'AdvancedSearch.kt').read_text()
mobile=(root/'SearchMobileFragment.kt').read_text()
assert 'ALL("Tutti"), YES("Audio italiano prioritario"), NO("Lingua originale")' in model
assert 'requiresVerifiedItalian: Boolean get() = this == YES' in model
assert tv.count('AdvancedSearchFilters.ItalianFilter.entries.toList()') >= 2
assert 'ItalianFilter.entries.toList().filter' not in tv
assert 'italianSelector?.selectValue(saved.italian)' in tv
assert 'AdvancedSearchFilters.ItalianFilter.entries.map { it.label }' in ui
assert 'italian_choice_v2' in save
assert 'val italian: AdvancedSearchFilters.ItalianFilter = AdvancedSearchFilters.ItalianFilter.YES' in save
assert 'italian = enumValue("italian_choice_v3", AdvancedSearchFilters.ItalianFilter.values(), AdvancedSearchFilters.ItalianFilter.YES)' in save
assert 'e.putString("italian_choice_v3", state.italian.name)' in save
assert 'e.putString("italian_choice_v2", state.italian.name)' in save
assert 'saved.italian.ordinal' in mobile
assert 'if (advancedFilters.italian.requiresVerifiedItalian) movieGate.check' in vm
assert 'else emit(result)' in vm
assert 'advancedFilters = AdvancedSearchFilters(italian = AdvancedSearchFilters.ItalianFilter.YES)' in vm
assert 'advancedFilters = normalizeFilters(filters)' in vm
assert 'jumpDirectlyToSearch(currentPosition)' in tv
assert 'return openFiltersFromResults()' in tv
gate=(root/'ItalianMovieGate.kt').read_text()
assert 'Lab186AudioEvidenceStore.get' in gate
assert 'getServers(' not in gate and 'getVideo(' not in gate
assert 'StrictItalianSearchPolicy.permitsOnDemand' in gate
assert 'StrictItalianSearchPolicy.permitsItalianCatalogue' in gate
assert 'Lab186AudioEvidencePolicy.catalogueEvidence' in gate
assert 'provider !is TmdbProvider' in gate
assert 'StrictItalianSearchPolicy.italianMetadataCatalogue' in gate
assert 'StrictItalianSearchPolicy.localItalianMetadataCatalogue' in gate
assert 'audioMode == AdvancedSearchFilters.ItalianFilter.ALL) return !confirmedOnly' in gate
assert 'StrictItalianSearchPolicy.originalEdition' in gate
assert 'movieGate.check(result, lastSearchProviderName, advancedFilters.italian)' in vm
assert '(provider is TmdbProvider || !StrictItalianSearchPolicy.italianCatalogue(provider.language))' not in vm
assert 'movieGate.hasVisible' in vm
assert 'is IptvProvider' in gate
from xml.etree import ElementTree as ET
proofs = list(Path('app/build/test-results/testDebugUnitTest').glob('*StrictItalianSearchPolicyTest.xml'))
assert proofs, 'StrictItalianSearchPolicy JUnit missing'
report = ET.parse(proofs[0]).getroot()
assert int(report.attrib.get('tests',0)) >= 3
assert int(report.attrib.get('failures',0)) == int(report.attrib.get('errors',0)) == 0
# New behavior must be backed by passing JUnit cases rather than only text assertions.
for cls,case in [('Lab150AdvancedFiltersTest','neutralAudioDoesNotForceItalianOrCountry'),
                 ('Lab153NavigationTest','onePosterHasDirectRightShortcutButEmptyGridDoesNot'),
                 ('StrictItalianSearchPolicyTest','initialUserFilterIsVerifiedItalian'),
                 ('StrictItalianSearchPolicyTest','originalCatalogueEvidenceDoesNotFollowTransientSelection'),
                 ('WebChallengePresentationPolicyTest','fastVerificationDoesNotOpenWindow'),
                 ('WebChallengePresentationPolicyTest','persistentVerificationRemainsVisibleToUser'),
                 ('WebChallengePresentationPolicyTest','noChallengeOrMissingObservationDoesNotShow'),
                 ('StrictItalianSearchPolicyTest','italianSourceAcceptsUnknownButNotKnownForeignOrForeignSource'),
                 ('StrictItalianSearchPolicyTest','italianMetadataVisibilityDoesNotClaimConfirmedAudio'),
                 ('StrictItalianSearchPolicyTest','italianWatchInfoIsNotAnArbitraryPlaybackEndpoint'),
                 ('StrictItalianSearchPolicyTest','tmdbVirtualItalianIdentityIsLocalMetadataNotPlaybackEvidence'),
                 ('StrictItalianSearchPolicyTest','originalAudioRequiresExplicitEditionNotLanguageOrSubtitleGuess'),
                 ('StrictItalianSearchPolicyTest','localTmdbGateRetainsFilmAndSeriesPosters'),
                 ('Lab186AudioEvidencePolicyTest','catalogueEditionTagsRecognizeItalianWithoutInventingAudio'),
                 ('Lab186AudioEvidencePolicyTest','unknownTrackCodeIsNotProofOfForeignAndTrackLabelIsSecondary'),
                 ('Lab152GlobalCatalogTest','editionTagsMergeButDistinctCatalogueEndpointsRemainAlternatives'),
                 ('TrailerPreviewPolicyTest','previewMustHaveThreeCardWidthAndOfficialAudioRespectsSetting')]:
    records=list(Path('app/build/test-results/testDebugUnitTest').glob('*'+cls+'.xml'))
    assert records, cls+' JUnit missing'
    checked=ET.parse(records[0]).getroot()
    assert int(checked.attrib.get('failures',0)) == int(checked.attrib.get('errors',0)) == 0
    cases=[t for t in checked.findall('testcase') if t.attrib.get('name','').split('(')[0] == case]
    assert len(cases) == 1 and all(cases[0].find(tag) is None for tag in ('failure','error','skipped')), case+' did not pass'
assert 'with_original_language"] = "it"' not in vm
print('SCUDO360_LANGUAGE_SOURCE_COMPATIBLE')

