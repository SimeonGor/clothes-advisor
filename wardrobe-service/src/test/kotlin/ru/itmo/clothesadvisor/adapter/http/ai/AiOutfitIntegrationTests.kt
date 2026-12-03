package ru.itmo.clothesadvisor.adapter.http.ai

import com.jayway.jsonpath.JsonPath
import io.micrometer.core.instrument.MeterRegistry
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.mockito.ArgumentMatchers.any as anyArgument
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import ru.itmo.clothesadvisor.adapter.file.anyFileId
import ru.itmo.clothesadvisor.adapter.recommendation.RecommendationClient
import ru.itmo.clothesadvisor.config.AccountBackedIntegrationTest
import ru.itmo.clothesadvisor.config.TestTimeConfiguration
import ru.itmo.clothesadvisor.config.insertItem
import ru.itmo.clothesadvisor.config.insertUser
import ru.itmo.clothesadvisor.config.updateUserRoleAndStatus
import ru.itmo.clothesadvisor.adapter.account.AccountUserResponse
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionRequest
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionResponse
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionStylePreferences
import ru.itmo.clothesadvisor.adapter.recommendation.ItemSelectionWeather
import ru.itmo.clothesadvisor.adapter.http.wardrobe.CreateWardrobeItemRequest
import ru.itmo.clothesadvisor.adapter.http.wardrobe.UpdateWardrobeItemRequest
import ru.itmo.clothesadvisor.domain.ai.AiSelectionException
import ru.itmo.clothesadvisor.domain.ai.AiSelectionFailure
import ru.itmo.clothesadvisor.adapter.account.UserRole
import ru.itmo.clothesadvisor.adapter.account.UserStatus
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitItemRepository
import ru.itmo.clothesadvisor.adapter.persistence.outfit.OutfitRepository
import ru.itmo.clothesadvisor.adapter.persistence.preferences.StylePreferencesRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemPhotoRepository
import ru.itmo.clothesadvisor.adapter.persistence.wardrobe.WardrobeItemRepository
import ru.itmo.clothesadvisor.adapter.account.CurrentUserService
import ru.itmo.clothesadvisor.adapter.wardrobe.WardrobeItemPhotoService
import ru.itmo.clothesadvisor.adapter.wardrobe.WardrobeItemService
import ru.itmo.clothesadvisor.domain.wardrobe.WardrobeItemAvailability
import ru.itmo.clothesadvisor.adapter.file.PhotoStorageUnavailableException
import ru.itmo.clothesadvisor.adapter.file.FileClient

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestTimeConfiguration::class)
class AiOutfitIntegrationTests : AccountBackedIntegrationTest() {
    @LocalServerPort private var port: Int = 0
    @Autowired private lateinit var items: WardrobeItemService
    @Autowired private lateinit var photoService: WardrobeItemPhotoService
    @Autowired private lateinit var jdbc: JdbcTemplate
    @Autowired private lateinit var transactionManager: PlatformTransactionManager
    @Autowired private lateinit var meters: MeterRegistry
    @MockitoBean private lateinit var fileClient: FileClient
    @MockitoBean private lateinit var provider: RecommendationClient
    @MockitoSpyBean private lateinit var wardrobe: WardrobeItemRepository
    @MockitoSpyBean private lateinit var photos: WardrobeItemPhotoRepository
    @MockitoSpyBean private lateinit var composition: OutfitItemRepository
    @MockitoSpyBean private lateinit var outfits: OutfitRepository
    @MockitoSpyBean private lateinit var currentUsers: CurrentUserService
    @MockitoSpyBean private lateinit var preferences: StylePreferencesRepository
    private val http = HttpClient.newHttpClient()
    private val providerCalls = AtomicInteger()
    private val downloaded = mutableListOf<UUID>()
    private var onDownload: () -> Unit = {}
    private var select: (ItemSelectionRequest) -> ItemSelectionResponse = { selection ->
        ItemSelectionResponse(selection.candidates.map { it.itemId }.reversed(), "Подходит для погоды.")
    }

    @BeforeEach
    fun externalCallsOutsideTransactions() {
        doAnswer { call ->
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
                assertThat(meters.get("wardrobe.ai.active").gauge().value()).isEqualTo(1.0)
                mockingDetails(preferences).mockCreationSettings.defaultAnswer.answer(call)
            }
            .`when`(preferences)
            .findByOwnerId(anyLong())
        doAnswer { call ->
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
                mockingDetails(currentUsers).mockCreationSettings.defaultAnswer.answer(call)
            }
            .`when`(currentUsers)
            .requireActive(anyLong())
        doAnswer { call ->
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
                assertThat(Thread.currentThread().name).startsWith("boundedElastic-")
                assertThat(Schedulers.isInNonBlockingThread()).isFalse()
                downloaded += call.getArgument<UUID>(0)
                onDownload()
                Mono.just(byteArrayOf(1, 2, 3))
            }
            .`when`(fileClient)
            .get(anyFileId(), anyString(), anyLong())
        val weather =
            ItemSelectionWeather(BigDecimal.ZERO, BigDecimal.ONE, "", "")
        val selection = ItemSelectionRequest(weather, emptyList())
        doAnswer { call ->
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse()
                assertThat(Thread.currentThread().name).startsWith("boundedElastic-")
                assertThat(Schedulers.isInNonBlockingThread()).isFalse()
                providerCalls.incrementAndGet()
                val actual = call.getArgument<ItemSelectionRequest>(0)
                assertThat(actual.weather.temperatureC).isEqualByComparingTo(TEMPERATURE)
                assertThat(actual.weather.precipitationCode).isNotBlank()
                assertThat(actual.weather.precipitationName).isNotBlank()
                select(actual)
            }
            .`when`(provider)
            .select(anyArgument(ItemSelectionRequest::class.java) ?: selection)
    }

    @AfterEach fun close() = http.close()

    @ParameterizedTest(name = "admission while photo download waits={0}")
    @ValueSource(booleans = [true, false])
    fun `busy AI requests fail before preparation while health remains available`(
        duringDownload: Boolean,
    ) {
        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val itemId = item(owner)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val rejectedBefore = meters.get("wardrobe.ai.rejected").counter().count()
        val successBefore =
            meters.get("wardrobe.ai.duration").tag("outcome", "success").timer().count()
        val failureBefore =
            meters.get("wardrobe.ai.duration").tag("outcome", "failure").timer().count()
        val waitForRelease = {
            entered.countDown()
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue()
            Unit
        }
        if (duringDownload) onDownload = waitForRelease
        select = { selection ->
            if (!duringDownload) waitForRelease()
            ItemSelectionResponse(selection.candidates.map { it.itemId })
        }
        Executors.newSingleThreadExecutor().use { executor ->
            // when
            val creation =
                executor.submit(Callable { request("POST", actorId = actorId, body = body()) })
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue()
                assertThat(creation.isDone).isFalse()
                val busy = request("POST", actorId = actorId, body = body())
                val busyReplacement = request("POST", "/api/outfits/999999/ai-replacements", actorId,
                    """{"name":"New","replaceItemIds":[1]}""")
                val busyCapsule = request("POST", "/api/me/capsules/ai", actorId, body())
                val health =
                    http.send(
                        HttpRequest.newBuilder(URI("http://localhost:$port/actuator/health"))
                            .timeout(Duration.ofSeconds(2))
                            .GET()
                            .build(),
                        HttpResponse.BodyHandlers.ofString(),
                    )

                // then
                assertEmpty(busy, 503)
                assertEmpty(busyReplacement, 503)
                assertEmpty(busyCapsule, 503)
                assertThat(health.statusCode()).isEqualTo(200)
                assertThat(creation.isDone).isFalse()
                verify(wardrobe).findAvailableOwnedItemsWithPhotos(owner.id, 21)
                verify(photos).findFirstByItemIdOrderByIdAsc(itemId)
                verify(preferences).findByOwnerId(owner.id)
                verifyNoMoreInteractions(preferences)
                assertThat(downloaded).containsExactly(firstFileId(itemId))
                assertThat(providerCalls).hasValue(if (duringDownload) 0 else 1)
                assertThat(meters.get("wardrobe.ai.active").gauge().value()).isEqualTo(1.0)
                assertThat(meters.get("wardrobe.ai.rejected").counter().count())
                    .isEqualTo(rejectedBefore + 3)
                assertThat(meters.get("wardrobe.ai.duration").tag("outcome", "success").timer().count())
                    .isEqualTo(successBefore)
                assertThat(meters.get("wardrobe.ai.duration").tag("outcome", "failure").timer().count())
                    .isEqualTo(failureBefore)

                // when
                release.countDown()
                val created = creation.get(20, TimeUnit.SECONDS)

                // then
                assertThat(created.statusCode()).isEqualTo(201)
                val outfitId = number(dto(created), "id")
                assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)
                assertThat(
                        jdbc.queryForList(
                            "SELECT wardrobe_item_id FROM outfit_item WHERE outfit_id = ?",
                            Long::class.java,
                            outfitId,
                        ),
                    )
                    .containsExactly(itemId)

                // when
                val next = request("POST", actorId = actorId, body = body())

                // then
                assertThat(next.statusCode()).isEqualTo(201)
                assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(2)
                assertThat(providerCalls).hasValue(2)
                assertThat(meters.get("wardrobe.ai.active").gauge().value()).isZero()
                assertThat(meters.get("wardrobe.ai.duration").tag("outcome", "success").timer().count())
                    .isEqualTo(successBefore + 2)
                assertThat(meters.get("wardrobe.ai.duration").tag("outcome", "failure").timer().count())
                    .isEqualTo(failureBefore)
            } finally {
                release.countDown()
                creation.cancel(true)
            }
        }
    }

    @Test
    fun `absent null and explicit candidates save immutable AI outfits available through the existing outfit API with exact weather`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val first = item(owner)
        val second = item(owner)
        val noPhoto = item(owner, false)
        photo(first, UUID.randomUUID())
        item(user())
        select = { request ->
            assertThat(request.candidates.map { it.itemId }).containsExactly(first, second)
            assertThat(request.stylePreferences).isNull()
            assertThat(downloaded.takeLast(2)).containsExactly(firstFileId(first), firstFileId(second))
            ItemSelectionResponse(listOf(second, first))
        }
        for (candidates in listOf(null, "null", "[$second,$noPhoto,$first]")) {

            // given: this candidate selection mode

            // when

            // when
            val created = request("POST", actorId = actorId, body = body(candidates))

            // then

            // then
            assertThat(created.statusCode()).isEqualTo(201)
            val row = dto(created)
            val id = number(row, "id")
            assertThat(created.headers().firstValue("Location")).hasValue("/api/outfits/$id")
            assertThat(number(row, "ownerId")).isEqualTo(owner.id)
            assertThat(number(row, "authorId")).isEqualTo(owner.id)
            assertThat(row["source"]).isEqualTo("AI")
            assertThat(row["createdAt"])
                .isEqualTo(
                    jdbc
                        .queryForObject(
                            "SELECT created_at FROM outfit WHERE id = ?",
                            java.sql.Timestamp::class.java,
                            id,
                        )!!
                        .toInstant()
                        .toString(),
                )
            assertThat((row["itemIds"] as List<*>).map { (it as Number).toLong() })
                .containsExactly(second, first)

            // when
            val read = request("GET", "/api/outfits/$id", actorId)

            // then
            assertThat(dto(read)).isEqualTo(row)
            assertThat(read.body())
                .contains("\"temperatureC\":$TEMPERATURE", "\"windSpeedMps\":$WIND")

            // when
            val immutableUpdateStatus =
                request("PUT", "/api/outfits/$id", actorId, body()).statusCode()

            // then
            assertThat(immutableUpdateStatus).isEqualTo(405)
        }
        assertThat(downloaded)
            .containsExactly(
                firstFileId(first),
                firstFileId(second),
                firstFileId(first),
                firstFileId(second),
                firstFileId(first),
                firstFileId(second),
            )
        assertThat(providerCalls).hasValue(3)

        // when
        val listedOutfits =
            JsonPath.read<List<Any>>(request("GET", "/api/outfits", actorId).body(), "$")

        // then
        assertThat(listedOutfits).hasSize(3)
    }

    @Test
    fun `owner profile is frozen before downloads while replay keeps its result and a new key reads the update`() {
        // given
        val owner = connectedUser()
        val itemId = item(owner)
        val foreign = user()
        jdbc.update("""INSERT INTO style_preferences
            (owner_id, preferred_colors_and_materials, avoidances, additional_wishes, version)
            VALUES (?, 'Foreign colors', 'Foreign avoidances', 'Foreign wishes', 1)""", foreign.id)
        jdbc.update("""INSERT INTO style_preferences
            (owner_id, preferred_colors_and_materials, avoidances, additional_wishes, version)
            VALUES (?, '  Blue  ', 'Wool', 'Loose fit', 1)""", owner.id)
        val received = mutableListOf<ItemSelectionStylePreferences?>()
        select = { selection ->
            received += selection.stylePreferences
            ItemSelectionResponse(listOf(itemId), "Подходит.")
        }
        onDownload = {
            jdbc.update("""UPDATE style_preferences SET preferred_colors_and_materials = 'Red',
                version = version + 1, modified_at = CURRENT_TIMESTAMP WHERE owner_id = ?""", owner.id)
        }

        // when
        val created = request("POST", actorId = actorId(owner), body = body(), key = "profile-first")
        onDownload = {}
        val replay = request("POST", actorId = actorId(owner), body = body(), key = "profile-first")

        // then
        assertThat(created.statusCode()).isEqualTo(201)
        assertThat(replay.statusCode()).isEqualTo(201)
        assertThat(replay.body()).isEqualTo(created.body())
        assertThat(received).containsExactly(ItemSelectionStylePreferences("  Blue  ", "Wool", "Loose fit"))
        assertThat(downloaded).containsExactly(firstFileId(itemId))
        assertThat(providerCalls).hasValue(1)
        verify(preferences).findByOwnerId(owner.id)
        verifyNoMoreInteractions(preferences)

        // when
        val next = request("POST", actorId = actorId(owner), body = body(), key = "profile-next")

        // then
        assertThat(next.statusCode()).isEqualTo(201)
        assertThat(number(dto(next), "id")).isNotEqualTo(number(dto(created), "id"))
        assertThat(received).containsExactly(
            ItemSelectionStylePreferences("  Blue  ", "Wool", "Loose fit"),
            ItemSelectionStylePreferences("Red", "Wool", "Loose fit"),
        )
        assertThat(providerCalls).hasValue(2)
        verify(preferences, times(2)).findByOwnerId(owner.id)
        verifyNoMoreInteractions(preferences)
    }

    @Test
    fun `selection context and maximum explanation are preserved by database create list and detail`() {
        // given
        val owner = connectedUser()
        val actor = actorId(owner)
        item(owner)
        val occasion = "  Work  "
        val style = "s".repeat(300)
        val explanation = "  Тёплый слой.\n".padEnd(1998, 'я') + "  "
        assertThat(explanation).hasSize(2000)
        select = { selection ->
            assertThat(selection.occasion).isEqualTo(occasion)
            assertThat(selection.preferredStyle).isEqualTo(style)
            ItemSelectionResponse(selection.candidates.map { it.itemId }, explanation)
        }
        val input = body().dropLast(1) + """, "occasion":"$occasion", "preferredStyle":"$style"}"""

        // when
        val created = request("POST", actorId = actor, body = input)

        // then
        assertThat(created.statusCode()).isEqualTo(201)
        val row = dto(created)
        val id = number(row, "id")
        assertThat(row["occasion"]).isEqualTo(occasion)
        assertThat(row["preferredStyle"]).isEqualTo(style)
        assertThat(row["explanation"]).isEqualTo(explanation)
        assertThat(jdbc.queryForMap("SELECT occasion, preferred_style, explanation FROM outfit WHERE id = ?", id))
            .containsEntry("occasion", occasion).containsEntry("preferred_style", style)
            .containsEntry("explanation", explanation)

        // when
        val detail = request("GET", "/api/outfits/$id", actor)
        val listed = request("GET", "/api/outfits", actor)

        // then
        assertThat(dto(detail)).isEqualTo(row)
        assertThat(JsonPath.read<List<Map<String, Any>>>(listed.body(), "$")).containsExactly(row)

        // given
        val stylist = user(UserRole.STYLIST)
        val admin = user(UserRole.ADMIN)
        jdbc.update("INSERT INTO access_grant (owner_id, stylist_id) VALUES (?, ?)", owner.id, stylist.id)
        for ((reader, path) in listOf(
            stylist to "/api/stylist/clients/${owner.id}/outfits",
            admin to "/api/admin/users/${owner.id}/outfits",
        )) {
            // when
            val readerDetail = request("GET", "$path/$id", actorId(reader))
            val readerList = request("GET", path, actorId(reader))

            // then
            assertThat(readerDetail.statusCode()).isEqualTo(200)
            assertThat(dto(readerDetail)["explanation"]).isEqualTo(explanation)
            assertThat(readerList.statusCode()).isEqualTo(200)
            assertThat(JsonPath.read<List<Map<String, Any>>>(readerList.body(), "$").single()["explanation"])
                .isEqualTo(explanation)
        }
    }

    @Test
    fun `known bad inputs do not touch storage or provider and foreign IDs remain 404 without photos`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val own = item(owner, false)
        val foreign = item(user(), false)
        for (ids in listOf("[]", "[0]", "[-1]", "[null]", "[$own,$own]", "[$own]", null)) {

            // when
            val invalidCandidatesStatus =
                request("POST", actorId = actorId, body = body(ids)).statusCode()

            // then
            assertThat(invalidCandidatesStatus).isEqualTo(400)
        }
        for (ids in listOf("[$foreign]", "[$own,$foreign]", "[9223372036854775807]")) {

            // when
            val foreignCandidatesStatus =
                request("POST", actorId = actorId, body = body(ids)).statusCode()

            // then
            assertThat(foreignCandidatesStatus).isEqualTo(404)
        }
        // given
        item(owner)
        for (invalid in
            listOf(
                body().replace("Daily", " "),
                body().replace("Daily", "x".repeat(301)),
                body().replace("\"precipitationTypeId\":1", "\"precipitationTypeId\":999999"),
                body().replace(WIND, "-1"),
                body().dropLast(1) + """, "occasion":"${"o".repeat(301)}"}""",
                body().dropLast(1) + """, "preferredStyle":"${"s".repeat(301)}"}""",
                "{}",
            )) {

            // when
            val invalidRequestStatus =
                request("POST", actorId = actorId, body = invalid).statusCode()

            // then
            assertThat(invalidRequestStatus).isEqualTo(400)
        }
        verifyNoInteractions(fileClient)
        assertThat(providerCalls).hasValue(0)
        assertNoOutfits(owner)
    }

    @Test
    fun `twenty candidates succeed twenty one fail and automatic query is bounded to twenty one`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val ids = List(20) { item(owner) }
        select = { ItemSelectionResponse(listOf(it.candidates.last().itemId)) }

        // when
        val maximumCandidatesStatus = request("POST", actorId = actorId, body = body()).statusCode()

        // then
        assertThat(maximumCandidatesStatus).isEqualTo(201)
        verify(wardrobe).findAvailableOwnedItemsWithPhotos(owner.id, 21)

        // given
        item(owner)
        val downloads = downloaded.size

        // when
        val oversizedAutomaticStatus =
            request("POST", actorId = actorId, body = body()).statusCode()

        // then
        assertThat(oversizedAutomaticStatus).isEqualTo(400)
        val all =
            jdbc.queryForList(
                "SELECT id FROM wardrobe_item WHERE owner_id = ? ORDER BY id",
                Long::class.java,
                owner.id,
            )

        // when
        val oversizedExplicitStatus =
            request("POST", actorId = actorId, body = body(all.toString())).statusCode()

        // then
        assertThat(oversizedExplicitStatus).isEqualTo(400)
        assertThat(downloaded).hasSize(downloads)
        assertThat(providerCalls).hasValue(1)

        // when
        val boundedExplicitStatus =
            request("POST", actorId = actorId, body = body(ids.toString())).statusCode()

        // then
        assertThat(boundedExplicitStatus).isEqualTo(201)
    }

    @Test
    fun `photo deletion after bounded query cannot hide an oversized wardrobe`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val ids = List(22) { item(owner) }
        val firstPhoto = firstPhoto(ids.first())
        doAnswer { call ->
                val rows = mockingDetails(wardrobe).mockCreationSettings.defaultAnswer.answer(call)
                Executors.newSingleThreadExecutor().use { executor ->
                    executor
                        .submit { photoService.delete(owner.id, ids.first(), firstPhoto) }
                        .get(5, TimeUnit.SECONDS)
                }
                rows
            }
            .`when`(wardrobe)
            .findAvailableOwnedItemsWithPhotos(owner.id, 21)

        // when
        val oversizedWardrobe = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(oversizedWardrobe, 400)
        assertThat(
                jdbc.queryForObject(
                    """
            SELECT count(DISTINCT wardrobe_item_id) FROM wardrobe_item_photo
            WHERE wardrobe_item_id IN (SELECT id FROM wardrobe_item WHERE owner_id = ?)
        """,
                    Long::class.java,
                    owner.id,
                ),
            )
            .isEqualTo(21)
        verifyNoInteractions(fileClient)
        assertThat(providerCalls).hasValue(0)
        assertNoOutfits(owner)
    }

    @Test
    fun `only active USER may call AI and selected owner overrides extra fields`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val id = item(owner)
        val blocked = user()
        val blockedActorId = actorId(blocked)
        jdbc.updateUserRoleAndStatus(blocked.id, blocked.role, UserStatus.BLOCKED)
        for ((callerId, status) in
            listOf(
                null to 401,
                "invalid" to 401,
                blockedActorId to 403,
                actorId(user(UserRole.STYLIST)) to 403,
                actorId(user(UserRole.ADMIN)) to 403,
            )) {

            // when
            val deniedActorStatus = request("POST", actorId = callerId, body = body()).statusCode()

            // then
            assertThat(deniedActorStatus).isEqualTo(status)
        }
        verifyNoInteractions(fileClient)

        // when
        val created =
            request(
                "POST",
                actorId = actorId,
                body =
                    body("[$id]").dropLast(1) +
                        ",\"ownerId\":${blocked.id},\"authorId\":${blocked.id},\"source\":\"USER\"}",
            )
        // then
        assertThat(created.statusCode()).isEqualTo(201)
        assertThat(number(dto(created), "ownerId")).isEqualTo(owner.id)
        assertThat(number(dto(created), "authorId")).isEqualTo(owner.id)
        assertThat(dto(created)["source"]).isEqualTo("AI")
    }

    @Test
    fun `other active USER cannot use connected account or touch credentials storage and provider`() {

        // given
        connectedUser()
        val foreign = user()
        item(foreign)

        // when
        val unconnectedAccount = request("POST", actorId = actorId(foreign), body = body())

        // then
        assertEmpty(unconnectedAccount, 503)
        verifyNoInteractions(provider, fileClient)
        assertNoOutfits(foreign)
    }

    @Test
    fun `unavailable recommendation is discovered after image reads without partial rows`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val id = item(owner)
        select = { throw AiSelectionException(AiSelectionFailure.UNAVAILABLE) }

        // when
        val unavailableProvider = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(unavailableProvider, 503)
        assertThat(downloaded).containsExactly(firstFileId(id))
        assertThat(providerCalls).hasValue(1)
        assertNoOutfits(owner)
    }

    @Test
    fun `remote and storage failures leave no outfit or partial rows`() {
        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        item(owner)

        for (failure in
            listOf(
                AiSelectionFailure.NO_OUTFIT,
                AiSelectionFailure.INVALID_RESPONSE,
                AiSelectionFailure.UNAVAILABLE,
                AiSelectionFailure.TIMEOUT,
            )) {

            // given: the next provider failure
            select = { throw AiSelectionException(failure) }

            // when
            val providerFailure = request("POST", actorId = actorId, body = body())

            // then
            assertEmpty(providerFailure, failure.status)
            assertNoOutfits(owner)
        }

        // given: storage now fails
        onDownload = { throw PhotoStorageUnavailableException() }

        // when
        val storageFailure = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(storageFailure, 503)
        assertNoOutfits(owner)
    }

    @Test
    fun `photo deletion during file download conflicts and skips OpenAI`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val id = item(owner)
        val photoId = firstPhoto(id)
        onDownload = { photoService.delete(owner.id, id, photoId) }

        // when
        val deletedPhoto = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(deletedPhoto, 409)
        assertThat(providerCalls).hasValue(0)
        assertNoOutfits(owner)
    }

    @Test
    fun `deletion of an unselected candidate during OpenAI conflicts and ordinary edits remain allowed`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val chosen = item(owner)
        val unused = item(owner)
        select = { _ ->
            items.delete(owner.id, unused, 1)
            ItemSelectionResponse(listOf(chosen))
        }

        // when
        val deletedCandidate = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(deletedCandidate, 409)
        assertNoOutfits(owner)

        // given: the next inference edits rather than deletes a candidate
        select = { _ ->
            items.update(
                owner.id,
                chosen,
                UpdateWardrobeItemRequest(1, "Edited", 1, "Black", "Wool"),
            )
            ItemSelectionResponse(listOf(chosen))
        }

        // when
        val editedCandidateStatus = request("POST", actorId = actorId, body = body()).statusCode()

        // then
        assertThat(editedCandidateStatus).isEqualTo(201)
    }

    @Test
    fun `account revocation during downloads or inference prevents persistence`() {

        // given
        for (duringDownload in listOf(true, false)) {

            // given: isolate each revocation timing
            resetMutableData()
            val owner = connectedUser()
            val actorId = actorId(owner)
            item(owner)
            if (duringDownload)
                onDownload = {
                    jdbc.updateUserRoleAndStatus(
                        owner.id,
                        UserRole.STYLIST,
                        UserStatus.ACTIVE,
                    )
                }
            else {
                onDownload = {}
                select = {
                    jdbc.updateUserRoleAndStatus(
                        owner.id,
                        owner.role,
                        UserStatus.BLOCKED,
                    )
                    ItemSelectionResponse(it.candidates.map { candidate -> candidate.itemId })
                }
            }

            // when
            val revokedActorStatus = request("POST", actorId = actorId, body = body()).statusCode()

            // then
            assertThat(revokedActorStatus).isEqualTo(403)
            assertNoOutfits(owner)
        }
        assertThat(providerCalls).hasValue(1)
    }

    @Test
    fun `login change during recommendation is unavailable before persistence`() {
        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val item = item(owner)
        select = {
            jdbc.update("UPDATE app_user SET login = ? WHERE id = ?", "renamed", owner.id)
            ItemSelectionResponse(listOf(item))
        }

        // when
        val response = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(response, 503)
        assertThat(providerCalls).hasValue(1)
        assertNoOutfits(owner)
    }

    @ParameterizedTest(name = "candidate lock wait with late account change={0}")
    @ValueSource(booleans = [true, false])
    fun `candidate lock preserves final authorization but rechecks source photos`(
        blockOwnerAccount: Boolean,
    ) {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val item = item(owner)
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val providerEntered = CountDownLatch(1)
        val blockerPid = AtomicInteger()
        select = { _ ->
            providerEntered.countDown()
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue()
            ItemSelectionResponse(listOf(item))
        }
        Executors.newFixedThreadPool(2).use { executor ->

            // when
            val creation =
                executor.submit(Callable { request("POST", actorId = actorId, body = body()) })
            assertThat(providerEntered.await(10, TimeUnit.SECONDS)).isTrue()
            val blocker =
                executor.submit(
                    Callable {
                        TransactionTemplate(transactionManager).executeWithoutResult {
                            blockerPid.set(
                                jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)!!,
                            )
                            jdbc.queryForObject(
                                "SELECT id FROM wardrobe_item WHERE id = ? FOR NO KEY UPDATE",
                                Long::class.java,
                                item,
                            )
                            if (blockOwnerAccount) {
                                jdbc.update(
                                    "UPDATE app_user SET status = 'BLOCKED' WHERE id = ?",
                                    owner.id,
                                )
                            } else {
                                jdbc.update(
                                    "DELETE FROM wardrobe_item_photo WHERE wardrobe_item_id = ?",
                                    item,
                                )
                            }
                            locked.countDown()
                            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue()
                        }
                    },
                )
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue()
                awaitBlockedBy(blockerPid.get())
            } finally {
                release.countDown()
            }
            blocker.get(15, TimeUnit.SECONDS)

            // then
            assertThat(creation.get(15, TimeUnit.SECONDS).statusCode())
                .isEqualTo(if (blockOwnerAccount) 201 else 409)
        }
        if (blockOwnerAccount) {
            assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)

            // when
            val nextRequest = request("POST", actorId = actorId, body = body())

            // then
            assertThat(nextRequest.statusCode()).isEqualTo(403)
            assertThat(dto(nextRequest)).containsEntry("error", "forbidden")
            assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)
        } else {
            assertNoOutfits(owner)
        }
    }

    @Test
    fun `shared item lock holds photo deletion behind final metadata check until creation commits`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        val item = item(owner)
        val photo = firstPhoto(item)
        val checked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reads = AtomicInteger()
        val creatorPid = AtomicInteger()
        doAnswer { call ->
                val value = mockingDetails(photos).mockCreationSettings.defaultAnswer.answer(call)
                if (reads.incrementAndGet() == 3) {
                    creatorPid.set(
                        jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)!!,
                    )
                    checked.countDown()
                    assertThat(release.await(10, TimeUnit.SECONDS)).isTrue()
                }
                value
            }
            .`when`(photos)
            .findByIdAndItemIdAndItemOwnerId(photo, item, owner.id)
        Executors.newFixedThreadPool(2).use { executor ->

            // when
            val creation =
                executor.submit(Callable { request("POST", actorId = actorId, body = body()) })
            assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue()
            val deletion =
                executor.submit(Callable { photoService.delete(owner.id, item, photo) })
            try {
                awaitBlockedBy(creatorPid.get())
            } finally {
                release.countDown()
            }

            // then
            assertThat(creation.get(15, TimeUnit.SECONDS).statusCode()).isEqualTo(201)
            deletion.get(15, TimeUnit.SECONDS)
        }
        assertThat(count("wardrobe_item_photo", "id", photo)).isZero()
        assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)
    }

    @Test
    fun `failure after composition write rolls back outfit weather and composition together`() {

        // given
        val owner = connectedUser()
        val actorId = actorId(owner)
        item(owner)
        var writtenId = 0L
        doAnswer { call ->
                org.mockito.Mockito.mockingDetails(call.mock)
                    .mockCreationSettings
                    .defaultAnswer
                    .answer(call)
                writtenId =
                    jdbc.queryForObject(
                        "SELECT id FROM outfit WHERE owner_id = ?",
                        Long::class.java,
                        owner.id,
                    )!!
                assertThat(count("outfit_weather", "outfit_id", writtenId)).isEqualTo(1)
                assertThat(count("outfit_item", "outfit_id", writtenId)).isEqualTo(1)
                assertThat(jdbc.queryForObject("SELECT explanation FROM outfit WHERE id = ?", String::class.java, writtenId))
                    .isEqualTo("Подходит для погоды.")
                throw DataIntegrityViolationException("synthetic failure after composition write")
            }
            .`when`(composition)
            .insertAll(anyList())

        // when
        val rolledBackCreation = request("POST", actorId = actorId, body = body())

        // then
        assertEmpty(rolledBackCreation, 409)
        assertThat(writtenId).isPositive()
        assertNoOutfits(owner)
        assertThat(count("outfit_weather", "outfit_id", writtenId)).isZero()
        assertThat(count("outfit_item", "outfit_id", writtenId)).isZero()
    }

    @ParameterizedTest
    @ValueSource(strings = ["USER", "STYLIST", "AI"])
    fun `replacement copies source context without changing source or ratings and replays after source deletion`(sourceType: String) {
        // given
        val owner = connectedUser()
        jdbc.update("""INSERT INTO style_preferences
            (owner_id, preferred_colors_and_materials, avoidances, additional_wishes, version)
            VALUES (?, 'Blue', '', 'Loose fit', 1)""", owner.id)
        val retained = item(owner)
        val removed = item(owner)
        val added = item(owner)
        val source = source(owner, listOf(retained, removed))
        val stylist = user(UserRole.STYLIST)
        jdbc.update("UPDATE outfit SET source = ?::outfit_source, occasion = '  Work  ', preferred_style = 'Classic' WHERE id = ?", sourceType, source)
        jdbc.update("""INSERT INTO outfit_rating (outfit_id, stylist_id, vote, version, created_at, modified_at)
            VALUES (?, ?, 'LIKE', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""", source, stylist.id)
        val original = request("GET", "/api/outfits/$source", actorId(owner)).body()
        val rating = jdbc.queryForMap("SELECT * FROM outfit_rating WHERE outfit_id = ?", source)
        select = { selection ->
            assertThat(selection.candidates.map { it.itemId }).containsExactly(added, retained)
            assertThat(selection.requiredItemIds).containsExactly(retained)
            assertThat(selection.occasion).isEqualTo("  Work  ")
            assertThat(selection.preferredStyle).isEqualTo("Classic")
            assertThat(selection.stylePreferences)
                .isEqualTo(ItemSelectionStylePreferences("Blue", "", "Loose fit"))
            ItemSelectionResponse(listOf(retained, added), "Подходит для работы.")
        }
        val path = "/api/outfits/$source/ai-replacements"
        val input = """{"name":"New","replaceItemIds":[$removed],"candidateItemIds":[$added,$removed]}"""

        // when
        val created = request("POST", path, actorId(owner), input, "replacement")

        // then
        assertThat(created.statusCode()).isEqualTo(201)
        val newId = number(dto(created), "id")
        assertThat(created.headers().firstValue("Location")).hasValue("/api/outfits/$newId")
        assertThat(dto(created)).containsEntry("source", "AI").containsEntry("name", "New")
            .containsEntry("occasion", "  Work  ").containsEntry("preferredStyle", "Classic")
            .containsEntry("explanation", "Подходит для работы.").containsEntry("likes", 0)
        assertThat(request("GET", "/api/outfits/$source", actorId(owner)).body()).isEqualTo(original)
        assertThat(jdbc.queryForMap("SELECT * FROM outfit_rating WHERE outfit_id = ?", source)).isEqualTo(rating)
        assertThat(jdbc.queryForObject("SELECT state FROM idempotency_command WHERE command_key = 'replacement'", String::class.java))
            .isEqualTo("SUCCEEDED")

        // when
        val changedBody = request("POST", path, actorId(owner), input.replace("New", "Other"), "replacement")
        val changedSource = request("POST", "/api/outfits/$newId/ai-replacements", actorId(owner), input, "replacement")
        jdbc.update("UPDATE style_preferences SET additional_wishes = 'Updated', version = 2 WHERE owner_id = ?", owner.id)
        request("DELETE", "/api/outfits/$source", actorId(owner))
        val replay = request("POST", path, actorId(owner), input, "replacement")

        // then
        assertThat(changedBody.statusCode()).isEqualTo(409)
        assertThat(changedSource.statusCode()).isEqualTo(409)
        assertThat(changedBody.body()).contains("idempotency_key_reused")
        assertThat(changedSource.body()).contains("idempotency_key_reused")
        assertThat(replay.statusCode()).isEqualTo(201)
        assertThat(replay.body()).isEqualTo(created.body())
        assertThat(providerCalls).hasValue(1)
        assertThat(downloaded).containsExactly(firstFileId(added), firstFileId(retained))
        verify(preferences).findByOwnerId(owner.id)
        verifyNoMoreInteractions(preferences)
    }

    @Test
    fun `replacement automatic candidates exclude removed items before the twenty candidate limit`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        val unavailable = List(22) { index ->
            item(owner).also { id ->
                jdbc.update("UPDATE wardrobe_item SET availability = ?::wardrobe_item_availability WHERE id = ?",
                    if (index % 2 == 0) "IN_LAUNDRY" else "STORED", id)
            }
        }
        val candidates = List(20) { item(owner) }
        val source = source(owner, listOf(removed, candidates.first()))
        val path = "/api/outfits/$source/ai-replacements"
        val input = """{"name":"New","replaceItemIds":[$removed]}"""
        select = { selection ->
            assertThat(selection.candidates.map { it.itemId }).containsExactlyElementsOf(candidates)
            assertThat(selection.requiredItemIds).containsExactly(candidates.first())
            ItemSelectionResponse(candidates, "Подходит.")
        }

        // when
        val accepted = request("POST", path, actorId(owner), input)

        // then
        assertThat(accepted.statusCode()).isEqualTo(201)
        assertThat(downloaded).hasSize(20).doesNotContain(firstFileId(removed))
        assertThat(downloaded).doesNotContainAnyElementsOf(unavailable.map { firstFileId(it) })
        verify(wardrobe).findAvailableOwnedItemsWithPhotosExcluding(owner.id, setOf(removed), 21)

        // when
        item(owner)
        val oversized = request("POST", path, actorId(owner), input)

        // then
        assertEmpty(oversized, 400)
        assertThat(downloaded).hasSize(20)
        assertThat(providerCalls).hasValue(1)
    }

    @Test
    fun `replacement HTTP validation and ownership reject requests before external calls`() {
        // given
        val owner = connectedUser()
        val retained = item(owner)
        val removed = item(owner)
        val foreign = item(user(), false)
        val source = source(owner, listOf(retained, removed))
        val path = "/api/outfits/$source/ai-replacements"
        val input = """{"name":"New","replaceItemIds":[$removed]}"""
        val invalid = listOf(
            input.replace("New", " "), input.replace("New", "x".repeat(301)),
            """{"name":"New"}""", """{"name":"New","replaceItemIds":null}""",
            """{"name":"New","replaceItemIds":[]}""", """{"name":"New","replaceItemIds":[null]}""",
            """{"name":"New","replaceItemIds":[0]}""", """{"name":"New","replaceItemIds":[$removed,$removed]}""",
            """{"name":"New","replaceItemIds":[$foreign]}""",
            input.dropLast(1) + """, "candidateItemIds":[]}""",
            input.dropLast(1) + """, "candidateItemIds":[$removed]}""",
        )
        for (body in invalid) {
            // when
            val response = request("POST", path, actorId(owner), body)

            // then
            assertThat(response.statusCode()).isEqualTo(400)
        }

        // when
        val hiddenCandidate = request("POST", path, actorId(owner), input.dropLast(1) + """, "candidateItemIds":[$removed,$foreign]}""")
        val hiddenSource = request("POST", "/api/outfits/999999/ai-replacements", actorId(owner), input)
        val other = user()
        val foreignSource = source(other, listOf(item(other)))
        val wrongOwner = request("POST", "/api/outfits/$foreignSource/ai-replacements", actorId(owner), input)

        // then
        assertEmpty(hiddenCandidate, 404)
        assertEmpty(hiddenSource, 404)
        assertEmpty(wrongOwner, 404)
        assertThat(downloaded).isEmpty()
        assertThat(providerCalls).hasValue(0)
    }

    @Test
    fun `replacing every item sends an empty required list and saves only new items`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        val added = item(owner)
        val source = source(owner, listOf(removed))
        select = { selection ->
            assertThat(selection.requiredItemIds).isEmpty()
            assertThat(selection.candidates.map { it.itemId }).containsExactly(added)
            ItemSelectionResponse(listOf(added), "Подходит.")
        }

        // when
        val created = request("POST", "/api/outfits/$source/ai-replacements", actorId(owner),
            """{"name":"New","replaceItemIds":[$removed],"candidateItemIds":null}""")

        // then
        assertThat(created.statusCode()).isEqualTo(201)
        assertThat(jdbc.queryForList("SELECT wardrobe_item_id FROM outfit_item WHERE outfit_id = ?", Long::class.java, number(dto(created), "id")))
            .containsExactly(added)
    }

    @Test
    fun `source deletion during selection returns conflict and failed idempotency is never retried`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        val added = item(owner)
        val source = source(owner, listOf(removed))
        val path = "/api/outfits/$source/ai-replacements"
        val input = """{"name":"New","replaceItemIds":[$removed]}"""
        select = {
            assertThat(request("DELETE", "/api/outfits/$source", actorId(owner)).statusCode()).isEqualTo(204)
            ItemSelectionResponse(listOf(added), "Подходит.")
        }

        // when
        val conflict = request("POST", path, actorId(owner), input, "deleted-source")
        val retry = request("POST", path, actorId(owner), input, "deleted-source")

        // then
        assertEmpty(conflict, 409)
        assertThat(retry.statusCode()).isEqualTo(409)
        assertThat(retry.body()).contains("idempotency_failed")
        assertNoOutfits(owner)
        assertThat(providerCalls).hasValue(1)
        assertThat(jdbc.queryForObject("SELECT response_json FROM idempotency_command WHERE command_key = 'deleted-source'", String::class.java)).isNull()
    }

    @Test
    fun `replacement rollback preserves source and does not commit idempotency result`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        item(owner)
        val source = source(owner, listOf(removed))
        var writtenId = 0L
        doAnswer { call ->
            mockingDetails(composition).mockCreationSettings.defaultAnswer.answer(call)
            writtenId = jdbc.queryForObject("SELECT id FROM outfit WHERE owner_id = ? AND id <> ?", Long::class.java, owner.id, source)!!
            throw DataIntegrityViolationException("synthetic replacement failure")
        }.`when`(composition).insertAll(anyList())

        // when
        val failure = request("POST", "/api/outfits/$source/ai-replacements", actorId(owner),
            """{"name":"New","replaceItemIds":[$removed]}""", "rollback")

        // then
        assertEmpty(failure, 409)
        assertThat(writtenId).isPositive()
        assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)
        assertThat(count("outfit", "id", source)).isEqualTo(1)
        assertThat(count("outfit_weather", "outfit_id", writtenId)).isZero()
        assertThat(count("outfit_item", "outfit_id", writtenId)).isZero()
        assertThat(jdbc.queryForMap("SELECT state, response_json FROM idempotency_command WHERE command_key = 'rollback'"))
            .containsEntry("state", "FAILED").containsEntry("response_json", null)
    }

    @Test
    fun `replacement final source lock holds deletion until atomic creation commits`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        item(owner)
        val source = source(owner, listOf(removed))
        val checked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val creatorPid = AtomicInteger()
        val locks = AtomicInteger()
        doAnswer { call ->
            val value = mockingDetails(outfits).mockCreationSettings.defaultAnswer.answer(call)
            if (locks.incrementAndGet() == 1) {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue()
                creatorPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)!!)
                checked.countDown()
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue()
            }
            value
        }.`when`(outfits).findLockedByIdAndOwnerId(source, owner.id)
        Executors.newFixedThreadPool(2).use { executor ->
            // when
            val creation = executor.submit(Callable {
                request("POST", "/api/outfits/$source/ai-replacements", actorId(owner),
                    """{"name":"New","replaceItemIds":[$removed]}""", "locked-source")
            })
            try {
                assertThat(checked.await(10, TimeUnit.SECONDS)).isTrue()
                val deletion = executor.submit(Callable { request("DELETE", "/api/outfits/$source", actorId(owner)) })
                try {
                    awaitBlockedBy(creatorPid.get(), "outfit")
                } finally {
                    release.countDown()
                }

                // then
                assertThat(creation.get(15, TimeUnit.SECONDS).statusCode()).isEqualTo(201)
                assertThat(deletion.get(15, TimeUnit.SECONDS).statusCode()).isEqualTo(204)
                assertThat(jdbc.queryForObject("SELECT state FROM idempotency_command WHERE command_key = 'locked-source'", String::class.java))
                    .isEqualTo("SUCCEEDED")
            } finally {
                release.countDown()
                creation.cancel(true)
            }
        }
    }

    @Test
    fun `replacement explicit candidates merge retained items and enforce combined photo limit`() {
        // given
        val owner = connectedUser()
        val removed = item(owner)
        val retained = item(owner)
        val added = List(20) { item(owner) }
        val withoutPhoto = item(owner, false)
        val source = source(owner, listOf(removed, retained))
        val path = "/api/outfits/$source/ai-replacements"
        val input = """{"name":"New","replaceItemIds":[$removed],"candidateItemIds":[${added.joinToString(",")}]}"""

        // when
        val oversized = request("POST", path, actorId(owner), input)

        // then
        assertEmpty(oversized, 400)
        assertThat(downloaded).isEmpty()
        assertThat(providerCalls).hasValue(0)

        // given
        select = { selection ->
            assertThat(selection.candidates.map { it.itemId }).containsExactly(retained, added.first())
            ItemSelectionResponse(listOf(retained, added.first()), "Подходит.")
        }

        // when
        val merged = request("POST", path, actorId(owner),
            """{"name":"New","replaceItemIds":[$removed],"candidateItemIds":[$retained,${added.first()},$withoutPhoto,$removed]}""")

        // then
        assertThat(merged.statusCode()).isEqualTo(201)
        assertThat(downloaded).containsExactly(firstFileId(retained), firstFileId(added.first()))

        // when
        photoService.delete(owner.id, retained, firstPhoto(retained))
        val missingRetainedPhoto = request("POST", path, actorId(owner), input)

        // then
        assertEmpty(missingRetainedPhoto, 400)
        assertThat(downloaded).hasSize(2)
        assertThat(providerCalls).hasValue(1)
    }

    @Test
    fun `automatic candidates filter unavailable rows before limit and explicit candidates preserve ownership errors`() {
        // given
        val owner = connectedUser()
        val unavailable = List(22) { index ->
            item(owner).also { id ->
                jdbc.update("UPDATE wardrobe_item SET availability = ?::wardrobe_item_availability WHERE id = ?",
                    if (index % 2 == 0) "IN_LAUNDRY" else "STORED", id)
            }
        }
        val available = item(owner)
        val withoutPhoto = item(owner, withPhoto = false)
        val foreign = item(user())
        select = { selection ->
            assertThat(selection.candidates.map { it.itemId }).containsExactly(available)
            ItemSelectionResponse(listOf(available))
        }

        // when
        val automatic = request("POST", actorId = actorId(owner), body = body())
        val explicit = request("POST", actorId = actorId(owner),
            body = body("[${unavailable.take(2).joinToString(",")},$withoutPhoto,$available]"))
        val forbidden = request("POST", actorId = actorId(owner), body = body("[${unavailable.first()},$foreign]"))
        val empty = request("POST", actorId = actorId(owner), body = body("[${unavailable.first()},$withoutPhoto]"))

        // then
        assertThat(automatic.statusCode()).isEqualTo(201)
        assertThat(explicit.statusCode()).isEqualTo(201)
        assertEmpty(forbidden, 404)
        assertEmpty(empty, 400)
        assertThat(downloaded).containsExactly(firstFileId(available), firstFileId(available))
        assertThat(providerCalls).hasValue(2)
    }

    @Test
    fun `unavailable retained item rejects replacement while manual outfits keep their composition`() {
        // given
        val owner = connectedUser()
        val retained = item(owner)
        val removed = item(owner)
        val added = item(owner)
        items.update(owner.id, retained,
            UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton", WardrobeItemAvailability.IN_LAUNDRY))
        val source = source(owner, listOf(retained, removed))
        val before = request("GET", "/api/outfits/$source", actorId(owner)).body()
        items.update(owner.id, retained,
            UpdateWardrobeItemRequest(2, "Shirt", 1, "White", "Cotton", WardrobeItemAvailability.STORED))

        // when
        val replacement = request("POST", "/api/outfits/$source/ai-replacements", actorId(owner),
            """{"name":"New","replaceItemIds":[$removed],"candidateItemIds":[$added]}""")
        val unchanged = request("GET", "/api/outfits/$source", actorId(owner))

        // then
        assertEmpty(replacement, 400)
        assertThat(unchanged.body()).isEqualTo(before)
        assertThat(downloaded).isEmpty()
        assertThat(providerCalls).hasValue(0)
        assertThat(count("outfit", "owner_id", owner.id)).isEqualTo(1)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `unselected candidate becoming unavailable during downloads or inference prevents saving`(duringDownload: Boolean) {
        // given
        val owner = connectedUser()
        val chosen = item(owner)
        val unused = item(owner)
        val changed = AtomicBoolean()
        val change = {
            if (changed.compareAndSet(false, true)) {
                items.update(owner.id, unused,
                    UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton", WardrobeItemAvailability.IN_LAUNDRY))
            }
            Unit
        }
        if (duringDownload) onDownload = change
        select = {
            if (!duringDownload) change()
            ItemSelectionResponse(listOf(chosen))
        }

        // when
        val response = request("POST", actorId = actorId(owner), body = body())

        // then
        assertEmpty(response, 409)
        assertNoOutfits(owner)
        assertThat(providerCalls).hasValue(1)
        assertThat(items.get(owner.id, unused).availability).isEqualTo(WardrobeItemAvailability.IN_LAUNDRY)
    }

    @Test
    fun `final shared lock observes availability committed while it waits`() {
        // given
        val owner = connectedUser()
        val id = item(owner)
        val providerEntered = CountDownLatch(1)
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockerPid = AtomicInteger()
        select = {
            providerEntered.countDown()
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue()
            ItemSelectionResponse(listOf(id))
        }
        Executors.newFixedThreadPool(2).use { executor ->
            // when
            val creation = executor.submit(Callable { request("POST", actorId = actorId(owner), body = body()) })
            assertThat(providerEntered.await(10, TimeUnit.SECONDS)).isTrue()
            val blocker = executor.submit(Callable {
                TransactionTemplate(transactionManager).executeWithoutResult {
                    blockerPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)!!)
                    items.update(owner.id, id,
                        UpdateWardrobeItemRequest(1, "Shirt", 1, "White", "Cotton", WardrobeItemAvailability.STORED))
                    locked.countDown()
                    assertThat(release.await(10, TimeUnit.SECONDS)).isTrue()
                }
            })
            try {
                assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue()
                awaitBlockedBy(blockerPid.get())
            } finally {
                release.countDown()
            }
            blocker.get(15, TimeUnit.SECONDS)

            // then
            assertEmpty(creation.get(15, TimeUnit.SECONDS), 409)
            assertNoOutfits(owner)
        }
    }

    private fun source(owner: AccountUserResponse, ids: List<Long>): Long {
        val input = body().dropLast(1) + """, "itemIds":[${ids.joinToString(",")}] }"""
        val created = request("POST", "/api/outfits", actorId(owner), input)
        assertThat(created.statusCode()).isEqualTo(201)
        return number(dto(created), "id")
    }

    private fun awaitBlockedBy(pid: Int, table: String = "wardrobe_item") {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            if (
                jdbc.queryForObject(
                    """SELECT count(*) FROM pg_stat_activity
                    WHERE ? = ANY(pg_blocking_pids(pid)) AND query LIKE ?
                    AND wait_event_type = 'Lock'""",
                    Long::class.java,
                    pid,
                    "%$table%",
                )!! > 0
            )
                return
            Thread.sleep(10)
        }
        throw AssertionError("Expected a $table lock waiter blocked by $pid")
    }

    private fun connectedUser(): AccountUserResponse = jdbc.insertUser("user", "!", UserRole.USER)

    private fun user(role: UserRole = UserRole.USER): AccountUserResponse =
        jdbc.insertUser(UUID.randomUUID().toString(), "!", role)

    private fun item(owner: AccountUserResponse, withPhoto: Boolean = true): Long {
        val id =
            jdbc.insertItem(owner.id, CreateWardrobeItemRequest("Shirt", 1, "White", "Cotton")).id
        if (withPhoto) photo(id, firstFileId(id))
        return id
    }

    private fun firstFileId(item: Long) = UUID(0, item)

    private fun photo(item: Long, fileId: UUID): Long =
        jdbc.queryForObject(
            """
        INSERT INTO wardrobe_item_photo (wardrobe_item_id, file_id, content_type, size_bytes, created_at)
        VALUES (?, ?, 'image/png', 3, ?) RETURNING id
    """,
            Long::class.java,
            item,
            fileId,
            java.sql.Timestamp.from(TestTimeConfiguration.FIXED_TIME),
        )!!

    private fun firstPhoto(item: Long): Long =
        jdbc.queryForObject(
            "SELECT id FROM wardrobe_item_photo WHERE wardrobe_item_id = ? ORDER BY id LIMIT 1",
            Long::class.java,
            item,
        )!!

    private fun actorId(user: AccountUserResponse): String = user.id.toString()

    private fun body(candidates: String? = null): String =
        """{"name":"Daily","weather":{"temperatureC":$TEMPERATURE,"precipitationTypeId":1,"windSpeedMps":$WIND}${candidates?.let { ",\"candidateItemIds\":$it" } ?: ""}}"""

    private fun request(
        method: String,
        path: String = "/api/outfits/ai",
        actorId: String? = null,
        body: String? = null,
        key: String? = null,
    ): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        if (actorId != null) builder.header("Authorization", bearer(actorId))
        if (body != null) builder.header("Content-Type", "application/json")
        if (key != null) builder.header("Idempotency-Key", key)
        return http.send(
            builder
                .method(
                    method,
                    body?.let(HttpRequest.BodyPublishers::ofString)
                        ?: HttpRequest.BodyPublishers.noBody(),
                )
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )
    }

    private fun dto(response: HttpResponse<String>): Map<String, Any> =
        JsonPath.read(response.body(), "$")

    private fun number(row: Map<String, Any>, key: String): Long =
        (row.getValue(key) as Number).toLong()

    private fun count(table: String, column: String, id: Long): Long =
        jdbc.queryForObject("SELECT count(*) FROM $table WHERE $column = ?", Long::class.java, id)!!

    private fun assertNoOutfits(owner: AccountUserResponse) =
        assertThat(count("outfit", "owner_id", owner.id)).isZero()

    private fun assertEmpty(response: HttpResponse<String>, status: Int) {
        assertThat(response.statusCode()).isEqualTo(status)
        assertThat(response.body()).isEmpty()
    }

    companion object {
        private const val TEMPERATURE = "-123.123456789123456789"
        private const val WIND = "1.123456789123456789"
    }
}
