package id.adesu.anilist.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Anime(
    val id: Int,
    val title: String,
    val english: String?,
    val cover: String?,
    val banner: String?,
    val description: String?,
    val format: String?,
    val episodes: Int?,
    val seasonYear: Int?,
    val score: Int?,
    val status: String?,
    val genres: List<String>
)

class AniListApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun request(query: String, variables: JSONObject = JSONObject(), token: String? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("query", query).put("variables", variables)
            val builder = Request.Builder()
                .url("https://graphql.anilist.co")
                .post(payload.toString().toRequestBody(jsonType))
                .header("Accept", "application/json")
            if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
            client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val message = runCatching { JSONObject(body).optJSONArray("errors")?.optJSONObject(0)?.optString("message") }.getOrNull()
                    throw IOException(message?.takeIf { it.isNotBlank() } ?: "AniList error: HTTP ${response.code}")
                }
                val result = JSONObject(body)
                if (result.has("errors")) throw IOException(result.getJSONArray("errors").optJSONObject(0)?.optString("message") ?: "GraphQL error")
                result.getJSONObject("data")
            }
        }

    suspend fun home(): List<Anime> {
        val query = """
            query {
              trending: Page(perPage: 20) {
                media(sort: TRENDING_DESC, type: ANIME, isAdult: false) { $mediaFields }
              }
            }
        """.trimIndent()
        return parseMedia(request(query).getJSONObject("trending").getJSONArray("media"))
    }

    suspend fun search(term: String): List<Anime> {
        val query = "query (\$search: String) { Page(perPage: 30) { media(search: \$search, type: ANIME, sort: SEARCH_MATCH, isAdult: false) { $mediaFields } } }"
        return parseMedia(request(query, JSONObject().put("search", term)).getJSONObject("Page").getJSONArray("media"))
    }

    suspend fun detail(id: Int): Anime {
        val query = "query (\$id: Int) { Media(id: \$id, type: ANIME) { $mediaFields description(asHtml: false) } }"
        return parseAnime(request(query, JSONObject().put("id", id)).getJSONObject("Media"))
    }

    suspend fun viewer(token: String): JSONObject =
        request("query { Viewer { id name avatar { large } statistics { anime { count minutesWatched episodesWatched } } } }", token = token)
            .getJSONObject("Viewer")

    suspend fun viewerList(token: String): List<Anime> {
        val query = "query { Viewer { mediaList(type: ANIME, sort: UPDATED_TIME_DESC) { media { $mediaFields } } } }"
        val arr = request(query, token = token).getJSONObject("Viewer").getJSONArray("mediaList")
        return (0 until arr.length()).map { parseAnime(arr.getJSONObject(it).getJSONObject("media")) }
    }

    suspend fun saveList(token: String, mediaId: Int, status: String) {
        val mutation = "mutation (\$mediaId: Int, \$status: MediaListStatus) { SaveMediaListEntry(mediaId: \$mediaId, status: \$status) { id status } }"
        request(mutation, JSONObject().put("mediaId", mediaId).put("status", status), token)
    }

    private val mediaFields = """
        id
        title { romaji english }
        coverImage { extraLarge large }
        bannerImage
        format
        episodes
        seasonYear
        averageScore
        status
        genres
    """.trimIndent()

    private fun parseMedia(array: org.json.JSONArray): List<Anime> =
        (0 until array.length()).map { parseAnime(array.getJSONObject(it)) }

    private fun parseAnime(o: JSONObject): Anime {
        val title = o.optJSONObject("title") ?: JSONObject()
        val cover = o.optJSONObject("coverImage") ?: JSONObject()
        val genresJson = o.optJSONArray("genres")
        val genres = if (genresJson == null) emptyList() else (0 until genresJson.length()).map { genresJson.optString(it) }
        return Anime(
            id = o.optInt("id"),
            title = title.optString("romaji").takeIf { it.isNotBlank() && it != "null" } ?: "Untitled",
            english = title.optString("english").takeIf { it.isNotBlank() && it != "null" },
            cover = cover.optString("extraLarge").takeIf { it.startsWith("http") }
                ?: cover.optString("large").takeIf { it.startsWith("http") },
            banner = o.optString("bannerImage").takeIf { it.startsWith("http") },
            description = o.optString("description").takeIf { it.isNotBlank() && it != "null" },
            format = o.optString("format").takeIf { it != "null" },
            episodes = if (o.isNull("episodes")) null else o.optInt("episodes"),
            seasonYear = if (o.isNull("seasonYear")) null else o.optInt("seasonYear"),
            score = if (o.isNull("averageScore")) null else o.optInt("averageScore"),
            status = o.optString("status").takeIf { it != "null" },
            genres = genres
        )
    }
}
