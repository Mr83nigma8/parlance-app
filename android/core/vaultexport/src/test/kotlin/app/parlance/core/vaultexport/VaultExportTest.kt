package app.parlance.core.vaultexport

import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

/** TEST DATA. All identities, handles, summaries, times and notes are invented. */
class VaultExportTest {
    private val codec = VaultExportCodec()
    private val p = VaultPerson("p-1", "Test Aster", 10, 12)
    private val q = VaultPerson("p-2", "Test Moss", 11, 14)
    private val f = VaultFact("f-1", p.id, "interest", "Test clay", Provenance.IMPORTED, false, 20, 21)
    private val h = VaultHandle("h-1", p.id, "app.test", "@TestCloud", true)
    private val note = ConversationSummary("s-1", p.id, "Test summary", 22)
    private val records = VaultRecords(listOf(p), listOf(f), listOf(h), listOf(note))
    private val both = records.copy(people = listOf(p, q))
    private val empty = VaultRecords()
    private val json = codec.encode(records, 42)
    private val withNote = codec.encode(records, 42, includeConversations = true)
    private val payload get() = Json.parseToJsonElement(json).jsonObject.getValue("payload").toString()

    /** Build well-checksummed synthetic schema fixtures so validation has to examine the records. */
    private fun fixture(body: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(body.encodeToByteArray()).toHexString()
        return """{"payload":$body,"sha256":"$digest"}"""
    }

    private fun rejected(reason: BackupError, action: () -> Unit) {
        val failure = assertThrows(BackupException::class.java) { action() }
        assertEquals(reason, failure.error)
        assertNull(failure.cause)
        assertEquals(reason.name, failure.message)
    }

    private fun corrupt(text: String) = rejected(BackupError.TAMPERED_OR_CORRUPT) { codec.decode(text) }
    private fun preview(incoming: VaultRecords, current: VaultRecords) =
        codec.decode(codec.encode(incoming, 42, true)).preview(current)

    @Test fun roundTripKeepsVersionAndExportTime() {
        val read = codec.decode(json)
        assertEquals(1, read.schemaVersion)
        assertEquals(42L, read.exportedAtMillis)
        assertEquals(records.copy(conversations = emptyList()), read.records)
    }

    @Test fun supportsEmptyBackups() {
        assertEquals(empty, codec.decode(codec.encode(empty, 0)).records)
    }

    @Test fun conversationsAreAbsentByDefault() {
        assertFalse(json.contains("conversations"))
        assertFalse(json.contains(note.summary))
        assertTrue(codec.decode(json).records.conversations.isEmpty())
    }

    @Test fun explicitOptInPreservesSummaries() {
        assertEquals(records, codec.decode(withNote).records)
    }

    @Test fun allProvenanceKindsAndConfirmationSurvive() {
        val facts = Provenance.entries.mapIndexed { i, source ->
            f.copy(id = "test-$i", provenance = source, confirmed = source == Provenance.USER_ENTERED)
        }
        val data = records.copy(facts = facts)
        assertEquals(facts, codec.decode(codec.encode(data, 42)).records.facts)
    }

    @Test fun handleConfirmationIsPreserved() {
        val data = records.copy(handles = listOf(h.copy(confirmed = false)))
        assertFalse(codec.decode(codec.encode(data, 42)).records.handles.single().confirmed)
    }

    @Test fun unicodeAndEscapesSurvive() {
        val data = records.copy(people = listOf(p.copy(displayName = "Test 🌙 é \"sky\"\n\\ test")))
        assertEquals(data.people, codec.decode(codec.encode(data, 42)).records.people)
    }

    @Test fun fixedTimestampProducesIdenticalJson() {
        assertEquals(json, codec.encode(records, 42))
    }

    @Test fun recordOrderingCannotChangeExport() {
        val data = both.copy(
            facts = listOf(f, f.copy(id = "f-2", personId = q.id)),
            handles = listOf(h, h.copy(id = "h-2", platform = "test.b")),
            conversations = listOf(note, note.copy(id = "s-2")),
        )
        val reversed = VaultRecords(data.people.reversed(), data.facts.reversed(),
            data.handles.reversed(), data.conversations.reversed())
        assertEquals(codec.encode(data, 42, true), codec.encode(reversed, 42, true))
    }

    @Test fun payloadHasIndependentSha256Digest() {
        assertEquals(fixture(payload), json)
        val digest = Json.parseToJsonElement(json).jsonObject.getValue("sha256").jsonPrimitive.content
        assertTrue(digest.matches(Regex("[a-f0-9]{64}")))
    }

    @Test fun modifiedNameFailsIntegrity() = corrupt(json.replace("Aster", "Comet"))
    @Test fun modifiedFactFailsIntegrity() = corrupt(json.replace("clay", "wood"))
    @Test fun modifiedHandleFailsIntegrity() = corrupt(json.replace("Cloud", "Ocean"))
    @Test fun modifiedTimestampFailsIntegrity() = corrupt(json.replace(":42,", ":43,"))
    @Test fun modifiedConversationFailsIntegrity() = corrupt(withNote.replace("summary\"", "changed\""))
    @Test fun truncatedInputIsCorrupt() = corrupt(json.dropLast(8))
    @Test fun emptyInputIsCorrupt() = corrupt("")
    @Test fun malformedJsonIsCorrupt() = corrupt("{unclosed")
    @Test fun wrongTopLevelTypeIsCorrupt() = corrupt("[]")
    @Test fun trailingDataFails() = corrupt(json + "{}")
    @Test fun missingDigestFails() = corrupt("""{"payload":$payload}""")
    @Test fun wrongDigestFails() = corrupt(json.replace(Regex("[a-f0-9]{64}"), "bad"))
    @Test fun duplicateKeysAreRejected() = corrupt(json.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1"))
    @Test fun missingRequiredFieldIsCorrupt() = corrupt(fixture(payload.replace("\"confirmed\":true", "").replace(",}", "}")))
    @Test fun unknownFieldsAreRejected() = corrupt(fixture(payload.replaceFirst("{", """{"extra":true,""")))
    @Test fun unknownProvenanceIsRejected() = corrupt(fixture(payload.replace("IMPORTED", "UNKNOWN")))

    @Test fun futureVersionFailsExplicitly() {
        val future = fixture(payload.replace("\"schemaVersion\":1", "\"schemaVersion\":2"))
        rejected(BackupError.UNSUPPORTED_VERSION) { codec.decode(future) }
    }

    @Test fun badDigestTakesPrecedenceOverOrphanCheck() {
        corrupt(json.replace("\"personId\":\"p-1\"", "\"personId\":\"p-9\""))
    }

    @Test fun rejectsDuplicatePersonIdsOnRead() {
        val body = Json.parseToJsonElement(codec.encode(both, 42)).jsonObject.getValue("payload").toString()
        rejected(BackupError.DUPLICATE_ID) { codec.decode(fixture(body.replace("p-2", "p-1"))) }
    }

    @Test fun rejectsDuplicateFactIdsOnRead() {
        val data = records.copy(facts = listOf(f, f.copy(id = "f-2")))
        val body = Json.parseToJsonElement(codec.encode(data, 42)).jsonObject.getValue("payload").toString()
        rejected(BackupError.DUPLICATE_ID) { codec.decode(fixture(body.replace("f-2", "f-1"))) }
    }

    @Test fun rejectsDuplicateHandleIdsOnRead() {
        val data = records.copy(handles = listOf(h, h.copy(id = "h-2", platform = "test.b")))
        val body = Json.parseToJsonElement(codec.encode(data, 42)).jsonObject.getValue("payload").toString()
        rejected(BackupError.DUPLICATE_ID) { codec.decode(fixture(body.replace("h-2", "h-1"))) }
    }

    @Test fun rejectsDuplicateSummaryIds() {
        rejected(BackupError.DUPLICATE_ID) { codec.encode(records.copy(conversations = listOf(note, note)), 42, true) }
    }

    @Test fun rejectsOrphanFactOnRead() {
        val broken = payload.replaceFirst("\"personId\":\"p-1\"", "\"personId\":\"missing\"")
        rejected(BackupError.ORPHAN) { codec.decode(fixture(broken)) }
    }

    @Test fun rejectsOrphanHandleOnRead() {
        val broken = payload.replace("\"personId\":\"p-1\",\"platform\"", "\"personId\":\"missing\",\"platform\"")
        rejected(BackupError.ORPHAN) { codec.decode(fixture(broken)) }
    }

    @Test fun rejectsOrphanConversation() {
        val data = records.copy(conversations = listOf(note.copy(personId = "missing")))
        rejected(BackupError.ORPHAN) { codec.encode(data, 42, true) }
    }

    @Test fun rejectsSharedHandleDespiteSpacingCaseAndAtSign() {
        val second = h.copy(id = "h-2", personId = q.id, platform = "APP.Test", handle = " testcloud ")
        val data = both.copy(handles = listOf(h, second.copy(handle = "testother")))
        val body = Json.parseToJsonElement(codec.encode(data, 42)).jsonObject.getValue("payload").toString()
        rejected(BackupError.DUPLICATE_HANDLE) { codec.decode(fixture(body.replace("testother", second.handle))) }
    }

    @Test fun formattedPhonesHaveTheSameOwnerRule() {
        val phone = h.copy(platform = "sms", handle = "+1 (555) 010-0001")
        val clone = phone.copy(id = "h-2", personId = q.id, handle = "+15550100001")
        rejected(BackupError.DUPLICATE_HANDLE) { codec.encode(both.copy(handles = listOf(phone, clone)), 42) }
    }

    @Test fun leadingPlusRemainsSignificant() {
        val a = h.copy(platform = "sms", handle = "+12345")
        val b = a.copy(id = "h-2", personId = q.id, handle = "12345")
        val data = both.copy(handles = listOf(a, b))
        assertEquals(data.handles, codec.decode(codec.encode(data, 42)).records.handles)
    }

    @Test fun sameHandleAcrossPlatformsIsAllowed() {
        val alt = h.copy(id = "h-2", personId = q.id, platform = "test.other")
        val data = both.copy(handles = listOf(h, alt))
        assertEquals(2, codec.decode(codec.encode(data, 42)).records.handles.size)
    }

    @Test fun rejectsEmptyHandleAfterNormalization() {
        rejected(BackupError.INVALID_RECORD) { codec.encode(records.copy(handles = listOf(h.copy(handle = " @ "))), 42) }
    }

    @Test fun rejectsBlankIds() {
        rejected(BackupError.INVALID_RECORD) { codec.encode(records.copy(facts = listOf(f.copy(id = " "))), 42) }
    }

    @Test fun rejectsReversedTimes() {
        rejected(BackupError.INVALID_RECORD) { codec.encode(records.copy(people = listOf(p.copy(updatedAtMillis = 2))), 42) }
    }

    @Test fun rejectsUnconfirmedUserEnteredFact() {
        val data = records.copy(facts = listOf(f.copy(provenance = Provenance.USER_ENTERED)))
        rejected(BackupError.INVALID_RECORD) { codec.encode(data, 42) }
    }

    @Test fun personLimitIsEnforcedOnRead() {
        val small = VaultExportCodec(BackupLimits(maxPeople = 1))
        rejected(BackupError.LIMIT_EXCEEDED) { small.decode(codec.encode(both, 42)) }
    }

    @Test fun perPersonLimitIsEnforcedOnRead() {
        val data = both.copy(facts = listOf(f, f.copy(id = "f-2")))
        val small = VaultExportCodec(BackupLimits(maxFactsPerPerson = 1))
        rejected(BackupError.LIMIT_EXCEEDED) { small.decode(codec.encode(data, 42)) }
    }

    @Test fun perPersonLimitIsIndependent() {
        val data = both.copy(facts = listOf(f, f.copy(id = "f-2", personId = q.id)))
        val small = VaultExportCodec(BackupLimits(maxFactsPerPerson = 1))
        assertEquals(2, small.decode(codec.encode(data, 42)).records.facts.size)
    }

    @Test fun exactPayloadBudgetFits() {
        val small = VaultExportCodec(BackupLimits(maxPayloadBytes = payload.encodeToByteArray().size))
        assertEquals(json, small.encode(records, 42))
        assertEquals(1, small.decode(json).records.people.size)
    }

    @Test fun countsUtf8BytesRatherThanCharacters() {
        val data = records.copy(people = listOf(p.copy(displayName = "Test 🌙🌙🌙")))
        val bytes = codec.encode(data, 42)
        val length = Json.parseToJsonElement(bytes).jsonObject.getValue("payload").toString().length
        val small = VaultExportCodec(BackupLimits(maxPayloadBytes = length))
        rejected(BackupError.LIMIT_EXCEEDED) { small.decode(bytes) }
        rejected(BackupError.LIMIT_EXCEEDED) { small.encode(data, 42) }
    }

    @Test fun rejectsHugeInvalidInputBeforeParsing() {
        rejected(BackupError.LIMIT_EXCEEDED) { VaultExportCodec(BackupLimits(maxPayloadBytes = 1)).decode("x".repeat(500)) }
    }

    @Test fun previewListsNewPeopleAndFacts() {
        val result = preview(records, empty)
        assertEquals(listOf(p.id), result.people.newIds)
        assertEquals(listOf(f.id), result.facts.newIds)
        assertEquals(listOf(h.id), result.handles.newIds)
        assertEquals(listOf(note.id), result.conversations.newIds)
        assertTrue(result.existingPeopleWithNewFacts.isEmpty())
        assertFalse(result.requiresReview)
    }

    @Test fun identicalRecordsAreAllSkipped() {
        val result = preview(records, records)
        assertEquals(listOf(p.id), result.people.unchangedIds)
        assertEquals(listOf(f.id), result.facts.unchangedIds)
        assertEquals(listOf(h.id), result.handles.unchangedIds)
        assertEquals(listOf(note.id), result.conversations.unchangedIds)
        assertFalse(result.requiresReview)
    }

    @Test fun twoNewFactsRequireOnePersonMerge() {
        val extra = f.copy(id = "f-2", value = "Test paint")
        val result = preview(records.copy(facts = listOf(f, extra)), records.copy(facts = emptyList()))
        assertEquals(listOf(p.id), result.existingPeopleWithNewFacts)
        assertEquals(listOf(f.id, extra.id), result.facts.newIds)
    }

    @Test fun sameNameCannotJoinDifferentPeople() {
        val current = VaultRecords(listOf(q.copy(displayName = p.displayName)))
        assertEquals(listOf(p.id), preview(records, current).people.newIds)
    }

    @Test fun handleConflictRequiresOwnerReview() {
        val old = h.copy(id = "h-2", personId = q.id, handle = " TESTCLOUD ")
        val result = preview(records, VaultRecords(listOf(q), handles = listOf(old)))
        assertTrue(result.requiresReview)
        assertEquals(listOf(HandleConflict(h.id, p.id, old.id, q.id)), result.handleConflicts)
        assertEquals(listOf(h.id), result.handles.reviewIds)
        assertTrue(result.handles.newIds.isEmpty())
    }

    @Test fun sameOwnerAndHandleWithNewIdDoesNotDuplicateLink() {
        val local = records.copy(handles = listOf(h.copy(id = "h-2", handle = "testcloud")))
        assertEquals(listOf(h.id), preview(records, local).handles.unchangedIds)
    }

    @Test fun changedFactUnderSameIdNeedsReview() {
        val changed = records.copy(facts = listOf(f.copy(value = "Test painting")))
        val result = preview(records, changed)
        assertTrue(result.requiresReview)
        assertEquals(listOf(f.id), result.facts.reviewIds)
        assertTrue(result.facts.newIds.isEmpty())
    }

    @Test fun previewNeverMutatesEitherSide() {
        val list = mutableListOf(q, p)
        val local = VaultRecords(list)
        val read = codec.decode(json)
        assertEquals(read.preview(local), read.preview(local))
        assertEquals(listOf(q, p), list)
        assertEquals(json, codec.encode(read.records, 42))
    }

    @Test fun validatedBackupCannotBeMutatedThroughListCasts() {
        val result = codec.decode(json)
        assertThrows(UnsupportedOperationException::class.java) { (result.records.people as MutableList).clear() }
        assertEquals(1, result.records.people.size)
    }

    @Test fun descriptionsAndErrorsNeverContainPrivateContent() {
        val read = codec.decode(withNote)
        val error = assertThrows(BackupException::class.java) { codec.decode(withNote.dropLast(5)) }
        val items = listOf(p, f, h, note, records, read, read.preview(empty), h.key(), error)
        for (item in items) {
            for (secret in listOf(p.displayName, f.value, h.handle, note.summary, "testcloud")) {
                assertFalse(item.toString().contains(secret))
            }
        }
    }
}
