package com.unera.social.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import com.unera.social.ui.components.VerifiedBadge
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import com.unera.social.model.Album
import com.unera.social.model.AlbumTrackInput
import com.unera.social.model.AudioTrack
import com.unera.social.model.Song
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay

private const val DEFAULT_MUSIC_COVER = "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp"

enum class MusicView {
    MUSIC,
    ALBUMS,
    ALBUM,
    DASHBOARD,
    UPLOAD,
    ARTIST
}

@Composable
fun MusicSystemScreen(
    currentUser: User,
    users: List<User>,
    songs: List<Song>,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    myTotalPlays: Long,
    trackPlays: Map<String, Long>,
    uploadProgress: Int?,
    uploadStatus: String?,
    isLoading: Boolean = false,
    onRefresh: () -> Unit = {},
    onPlayTrack: (AudioTrack) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLikeTrack: (String) -> Unit,
    onUploadSong: (title: String, artist: String, genre: String, album: String, coverUrl: String, audioUrl: String) -> Unit,
    onPublishSingle: ((title: String, artist: String, genre: String, album: String, coverUri: Uri, audioUri: Uri) -> Unit)? = null,
    onPublishAlbum: ((albumTitle: String, artist: String, genre: String, sharedCoverUri: Uri, tracks: List<AlbumTrackInput>) -> Unit)? = null,
    onDeleteUploadedSong: (String) -> Unit,
    onProfileClick: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeView by remember { mutableStateOf(MusicView.MUSIC) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedArtistId by remember { mutableStateOf<Long?>(null) }
    var selectedAlbumName by remember { mutableStateOf<String?>(null) }
    var selectedGenreChip by remember { mutableStateOf<String?>(null) }

    // Intercept back navigation
    BackHandler {
        if (activeView != MusicView.MUSIC) {
            if (activeView == MusicView.ALBUM) {
                activeView = MusicView.ALBUMS
            } else {
                activeView = MusicView.MUSIC
            }
        } else {
            onBack()
        }
    }

    // Albums computation
    val albums = remember(songs, users) {
        val grouped = mutableMapOf<String, MutableList<Song>>()
        songs.forEach { song ->
            val alb = song.album.ifBlank { "Single" }
            grouped.getOrPut(alb) { mutableListOf() }.add(song)
        }
        grouped.map { (name, albumSongs) ->
            val first = albumSongs.first()
            val uploader = users.find { it.id == first.uploaderId }
            Album(
                name = name,
                songs = albumSongs,
                cover = first.cover.ifBlank { DEFAULT_MUSIC_COVER },
                artist = uploader?.name ?: first.artist,
                totalTracks = albumSongs.size
            )
        }
    }

    val selectedAlbum = remember(albums, selectedAlbumName) {
        albums.find { it.name == selectedAlbumName }
    }

    // Hero rotating index
    var heroIndex by remember { mutableIntStateOf(0) }
    val featuredSongs = remember(songs) { songs.take(5) }
    val heroSong = featuredSongs.getOrNull(heroIndex) ?: songs.firstOrNull()

    LaunchedEffect(featuredSongs) {
        while (true) {
            delay(5000L)
            if (featuredSongs.isNotEmpty()) {
                heroIndex = (heroIndex + 1) % featuredSongs.size
            }
        }
    }

    // Search & Filtered songs
    val filteredSongs = remember(songs, searchQuery, selectedGenreChip) {
        var list = songs
        if (!selectedGenreChip.isNullOrBlank()) {
            list = list.filter { it.genre.equals(selectedGenreChip, ignoreCase = true) }
        }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.genre.lowercase().contains(q)
            }
        }
        list
    }

    // Sections for the feed
    val trendingSongs = remember(songs) { songs.sortedByDescending { it.stats.plays }.take(10) }
    val handpickedGems = remember(songs) { songs.sortedByDescending { it.stats.likes }.take(10) }
    val bestPicks = remember(songs) { songs.shuffled().take(10) }
    val freshReleases = remember(songs) { songs.takeLast(10).reversed() }

    fun playSongItem(song: Song) {
        val audioTrack = AudioTrack(
            id = song.id,
            title = song.title,
            artist = song.artist,
            duration = song.durationSeconds,
            url = song.audioUrl,
            uploaderId = song.uploaderId,
            cover = song.cover,
            type = "music",
            isVerified = song.isVerified,
            likesCount = song.stats.likes
        )
        onPlayTrack(audioTrack)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.bgScreen,
        topBar = {
            // Sticky Top Navigation Tabs (Flat Facebook Style)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.headerBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Back button
                    IconButton(
                        onClick = {
                            if (activeView != MusicView.MUSIC) {
                                if (activeView == MusicView.ALBUM) activeView = MusicView.ALBUMS
                                else activeView = MusicView.MUSIC
                            } else {
                                onBack()
                            }
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AppColors.headerIconBg)
                    ) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back",
                            tint = AppColors.headerIconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Tabs
                    ScrollableTabRow(
                        selectedTabIndex = when (activeView) {
                            MusicView.MUSIC -> 0
                            MusicView.ALBUMS, MusicView.ALBUM -> 1
                            MusicView.DASHBOARD, MusicView.UPLOAD -> 2
                            MusicView.ARTIST -> 3
                        },
                        edgePadding = 0.dp,
                        containerColor = Color.Transparent,
                        contentColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                        divider = {},
                        modifier = Modifier.weight(1f)
                    ) {
                        Tab(
                            selected = activeView == MusicView.MUSIC,
                            onClick = { activeView = MusicView.MUSIC },
                            text = {
                                Text(
                                    text = "MUSIC",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = if (activeView == MusicView.MUSIC) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        Tab(
                            selected = activeView == MusicView.ALBUMS || activeView == MusicView.ALBUM,
                            onClick = { activeView = MusicView.ALBUMS },
                            text = {
                                Text(
                                    text = "ALBUMS",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = if (activeView == MusicView.ALBUMS || activeView == MusicView.ALBUM) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        Tab(
                            selected = activeView == MusicView.DASHBOARD || activeView == MusicView.UPLOAD,
                            onClick = { activeView = MusicView.DASHBOARD },
                            text = {
                                Text(
                                    text = "STUDIO",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp,
                                    color = if (activeView == MusicView.DASHBOARD || activeView == MusicView.UPLOAD) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        if (selectedArtistId != null) {
                            Tab(
                                selected = activeView == MusicView.ARTIST,
                                onClick = { activeView = MusicView.ARTIST },
                                text = {
                                    Text(
                                        text = "ARTIST",
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        color = if (activeView == MusicView.ARTIST) {
                                            if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                        } else {
                                            if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
                HorizontalDivider(color = AppColors.headerDivider, thickness = 0.8.dp)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeView) {
                MusicView.MUSIC -> {
                    MusicFeedContent(
                        heroSong = heroSong,
                        searchQuery = searchQuery,
                        selectedGenre = selectedGenreChip,
                        trendingSongs = trendingSongs,
                        handpickedGems = handpickedGems,
                        bestPicks = bestPicks,
                        freshReleases = freshReleases,
                        filteredSongs = filteredSongs,
                        allSongs = songs,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        likedTrackKeys = likedTrackKeys,
                        trackPlays = trackPlays,
                        onSearchQueryChange = {
                            searchQuery = it
                            if (it.isNotBlank()) selectedGenreChip = null
                        },
                        onSelectGenre = { genre ->
                            if (selectedGenreChip == genre) {
                                selectedGenreChip = null
                            } else {
                                selectedGenreChip = genre
                                searchQuery = ""
                            }
                        },
                        isLoading = isLoading,
                        onRefresh = onRefresh,
                        onPlaySong = { playSongItem(it) },
                        onTogglePlay = onTogglePlay,
                        onToggleLikeSong = { onToggleLikeTrack(it.id) },
                        onOpenStudio = { activeView = MusicView.DASHBOARD },
                        onOpenAlbums = { activeView = MusicView.ALBUMS },
                        onArtistClick = { artistId ->
                            if (artistId > 0L) {
                                onProfileClick(artistId)
                            }
                        }
                    )
                }

                MusicView.ALBUMS -> {
                    AlbumsListContent(
                        albums = albums,
                        onSelectAlbum = { album ->
                            selectedAlbumName = album.name
                            activeView = MusicView.ALBUM
                        },
                        onArtistClick = { artistId ->
                            if (artistId > 0L) onProfileClick(artistId)
                        }
                    )
                }

                MusicView.ALBUM -> {
                    if (selectedAlbum != null) {
                        AlbumDetailContent(
                            album = selectedAlbum,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            likedTrackKeys = likedTrackKeys,
                            onPlaySong = { playSongItem(it) },
                            onPlayAll = {
                                val first = selectedAlbum.songs.firstOrNull()
                                if (first != null) playSongItem(first)
                            },
                            onToggleLikeSong = { onToggleLikeTrack(it.id) },
                            onBackToAlbums = { activeView = MusicView.ALBUMS },
                            onArtistClick = { artistId ->
                                if (artistId > 0L) onProfileClick(artistId)
                            }
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Album not found", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        }
                    }
                }

                MusicView.DASHBOARD -> {
                    CreatorStudioDashboard(
                        currentUser = currentUser,
                        userSongs = songs.filter { it.uploaderId == currentUser.id },
                        myTotalPlays = myTotalPlays,
                        trackPlays = trackPlays,
                        onOpenUpload = { activeView = MusicView.UPLOAD },
                        onPlaySong = { playSongItem(it) },
                        onDeleteSong = onDeleteUploadedSong
                    )
                }

                MusicView.UPLOAD -> {
                    UploadSongStudio(
                        currentUser = currentUser,
                        uploadProgress = uploadProgress,
                        uploadStatus = uploadStatus,
                        onBack = { activeView = MusicView.DASHBOARD },
                        onSubmitUpload = { title, artist, genre, album, cover, audio ->
                            onUploadSong(title, artist, genre, album, cover, audio)
                            activeView = MusicView.DASHBOARD
                        },
                        onPublishSingle = onPublishSingle?.let { publishFn ->
                            { title, artist, genre, album, coverUri, audioUri ->
                                publishFn(title, artist, genre, album, coverUri, audioUri)
                                activeView = MusicView.DASHBOARD
                            }
                        },
                        onPublishAlbum = onPublishAlbum?.let { publishFn ->
                            { albumTitle, artist, genre, coverUri, tracks ->
                                publishFn(albumTitle, artist, genre, coverUri, tracks)
                                activeView = MusicView.DASHBOARD
                            }
                        }
                    )
                }

                MusicView.ARTIST -> {
                    val artistUser = users.find { it.id == selectedArtistId }
                    val artistSongs = songs.filter { it.uploaderId == selectedArtistId }
                    ArtistProfileReleasesContent(
                        artistUser = artistUser,
                        artistSongs = artistSongs,
                        likedTrackKeys = likedTrackKeys,
                        onPlaySong = { playSongItem(it) },
                        onToggleLikeSong = { onToggleLikeTrack(it.id) },
                        onBack = { activeView = MusicView.MUSIC }
                    )
                }
            }
        }
    }
}

// ==========================================
// 1. MUSIC FEED VIEW CONTENT
// ==========================================

@Composable
private fun MusicFeedContent(
    heroSong: Song?,
    searchQuery: String,
    selectedGenre: String?,
    trendingSongs: List<Song>,
    handpickedGems: List<Song>,
    bestPicks: List<Song>,
    freshReleases: List<Song>,
    filteredSongs: List<Song>,
    allSongs: List<Song>,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    trackPlays: Map<String, Long>,
    isLoading: Boolean = false,
    onRefresh: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onPlaySong: (Song) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onOpenStudio: () -> Unit,
    onOpenAlbums: () -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val genres = listOf("Bongo Fleva", "Amapiano", "Afrobeats", "Hip Hop", "RnB", "Gospel")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Entertainment Header (Flat Facebook Style)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Header title & studio button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "F-Music",
                            color = AppColors.textPrimary,
                            fontSize = 28.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Discover trending sounds, creators and fresh vibes",
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }

                    Button(
                        onClick = onOpenStudio,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.primaryBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Studio", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Search input bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp),
                    placeholder = { Text("Search songs, artists...", color = AppColors.textMuted, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Search, contentDescription = null, tint = AppColors.textMuted)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(imageVector = Icons.Default.Close, contentDescription = "Clear", tint = AppColors.textMuted)
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = AppColors.bgCard,
                        unfocusedContainerColor = AppColors.bgCard,
                        focusedBorderColor = AppColors.primaryBlue,
                        unfocusedBorderColor = AppColors.border,
                        focusedTextColor = AppColors.textPrimary,
                        unfocusedTextColor = AppColors.textPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("music_search_bar"),
                    singleLine = true
                )

                // Hero Banner Card
                if (heroSong != null && searchQuery.isBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    HeroBannerCard(
                        song = heroSong,
                        trackPlays = trackPlays,
                        onPlay = { onPlaySong(heroSong) },
                        onArtistClick = { onArtistClick(heroSong.uploaderId) }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Quick Action Circles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    QuickActionItem(icon = Icons.Default.BarChart, label = "Charts", onClick = {})
                    QuickActionItem(icon = Icons.Default.Album, label = "Albums", onClick = onOpenAlbums)
                    QuickActionItem(icon = Icons.Default.QueueMusic, label = "Playlists", onClick = {})
                    QuickActionItem(icon = Icons.Default.Category, label = "Genres", onClick = {})
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Genre Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(genres) { genre ->
                        val isSelected = selectedGenre == genre
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (isSelected) AppColors.primaryBlue else AppColors.bgCard,
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (isSelected) AppColors.primaryBlue else AppColors.border),
                            modifier = Modifier.clickable { onSelectGenre(genre) }
                        ) {
                            Text(
                                text = genre,
                                color = if (isSelected) Color.White else AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = AppColors.border, thickness = 0.8.dp)
            }
        }

        // Mini Now Playing Strip (if playing) (Flat Facebook Style)
        if (currentTrack != null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.bgCard)
                        .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AsyncImage(
                                model = if (currentTrack.cover.isNotBlank()) currentTrack.cover else DEFAULT_MUSIC_COVER,
                                contentDescription = currentTrack.title,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                            Column {
                                Text("Now Playing", color = AppColors.textMuted, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                Text(
                                    currentTrack.title,
                                    color = AppColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    currentTrack.artist,
                                    color = AppColors.textSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable(enabled = currentTrack.uploaderId > 0L) {
                                        onArtistClick(currentTrack.uploaderId)
                                    }
                                )
                            }
                        }

                        IconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (isPlaying) AppColors.primaryBlue else AppColors.bgChip)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = if (isPlaying) Color.White else AppColors.textPrimary
                            )
                        }
                    }
                }
            }
        }

        // Feed content: If searching or genre selected, display results grid; else display horizontal rows
        if (searchQuery.isNotBlank() || selectedGenre != null) {
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "Search Results (${filteredSongs.size})" else "$selectedGenre Tracks (${filteredSongs.size})",
                        color = AppColors.textPrimary,
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            items(filteredSongs, key = { it.id }) { song ->
                SongRowItem(
                    song = song,
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    onPlay = { onPlaySong(song) },
                    onToggleLike = { onToggleLikeSong(song) },
                    onArtistClick = { onArtistClick(song.uploaderId) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        } else if (allSongs.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = AppColors.primaryBlue,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("Loading music catalog...", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.bgBlueTint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No Songs Available Yet",
                                color = AppColors.textPrimary,
                                fontSize = 18.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Be the first creator to distribute your music to the Feathered community!",
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onOpenStudio,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.primaryBlue,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Creator Studio", fontFamily = InterFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onRefresh,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.borderStrong),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = AppColors.textPrimary
                                    )
                                ) {
                                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Refresh", fontFamily = InterFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Horizontal Music Row: Trending
            item {
                HorizontalMusicSection(
                    title = "Trending",
                    subtitle = "Popular tracks with strong listener momentum",
                    songs = trendingSongs,
                    badgeText = { index -> if (index == 0) "HOT" else "#${index + 1}" },
                    badgeColor = { index -> if (index == 0) Color(0xFFFF7A00) else Color.Black.copy(alpha = 0.65f) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Handpicked Gems
            item {
                HorizontalMusicSection(
                    title = "Handpicked User Gems",
                    subtitle = "Quality tracks from Feathered creators",
                    songs = handpickedGems,
                    badgeText = { "GEM" },
                    badgeColor = { Color(0xFF1877F2) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Best Picks For You
            item {
                HorizontalMusicSection(
                    title = "Best Picks For You",
                    subtitle = "Balanced by plays, likes, freshness and creator fairness",
                    songs = bestPicks,
                    badgeText = { "TOP" },
                    badgeColor = { Color(0xFF1877F2) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Fresh Releases
            item {
                HorizontalMusicSection(
                    title = "Fresh Releases",
                    subtitle = "New music with early listener signals",
                    songs = freshReleases,
                    badgeText = { "NEW" },
                    badgeColor = { Color(0xFF10B981) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // All Songs Ranked List (Rank 1..15)
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = "All Songs",
                        color = AppColors.textPrimary,
                        fontSize = 22.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "A fresh ranked mix from all Feathered creators",
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            itemsIndexed(allSongs.take(20), key = { _, s -> s.id }) { index, song ->
                SongRankedListItem(
                    index = index + 1,
                    song = song,
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    isCurrent = currentTrack?.id == song.id,
                    onPlay = { onPlaySong(song) },
                    onToggleLike = { onToggleLikeSong(song) },
                    onArtistClick = { onArtistClick(song.uploaderId) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    song: Song,
    trackPlays: Map<String, Long>,
    onPlay: () -> Unit,
    onArtistClick: () -> Unit = {}
) {
    val plays = trackPlays["music:${song.id}"] ?: song.stats.plays

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onPlay)
    ) {
        AsyncImage(
            model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
            contentDescription = song.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        // Gradient overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.85f),
                            Color.Black.copy(alpha = 0.4f),
                            Color.Transparent
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.8f)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FEATURED",
                    color = if (AppColors.isLight) Color(0xFF93C5FD) else AppColors.primaryBlue,
                    fontSize = 11.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                        .padding(vertical = 2.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "${formatCompactNumber(plays)} plays",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.Black,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(AppColors.primaryBlue),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = AppColors.textPrimary,
            fontSize = 12.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun HorizontalMusicSection(
    title: String,
    subtitle: String,
    songs: List<Song>,
    badgeText: (Int) -> String,
    badgeColor: (Int) -> Color,
    likedTrackKeys: Set<String>,
    onPlaySong: (Song) -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onArtistClick: (Long) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = title,
                color = AppColors.textPrimary,
                fontSize = 22.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                MusicFeedCard(
                    song = song,
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    badge = badgeText(index),
                    badgeColor = badgeColor(index),
                    onPlay = { onPlaySong(song) },
                    onLike = { onToggleLikeSong(song) },
                    onArtistClick = { onArtistClick(song.uploaderId) }
                )
            }
        }
    }
}

@Composable
private fun MusicFeedCard(
    song: Song,
    isLiked: Boolean,
    badge: String,
    badgeColor: Color,
    onPlay: () -> Unit,
    onLike: () -> Unit,
    onArtistClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(160.dp)
            .clickable(onClick = onPlay)
    ) {
        // Artwork square with badge & like overlay
        Box(
            modifier = Modifier
                .size(160.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0B1120))
        ) {
            AsyncImage(
                model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
                contentDescription = song.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            // Badge top-left
            if (badge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeColor)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Like heart button top-right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { onLike() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }

            // Bottom gradient overlay with plays and duration
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.9f)
                            )
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = formatCompactNumber(song.stats.plays),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                    Text(
                        text = song.duration,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Title
        Text(
            text = song.title,
            color = AppColors.textPrimary,
            fontSize = 14.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Artist row with verified badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
        ) {
            Text(
                text = song.artist,
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (song.isVerified) {
                VerifiedBadge(size = 12.dp)
            }
        }
    }
}

@Composable
private fun SongRankedListItem(
    index: Int,
    song: Song,
    isLiked: Boolean,
    isCurrent: Boolean,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onArtistClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onPlay,
        color = if (isCurrent) AppColors.bgBlueTint else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "$index",
                color = AppColors.textSecondary,
                fontSize = 14.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(20.dp),
                textAlign = TextAlign.Center
            )

            AsyncImage(
                model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
                contentDescription = song.title,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = AppColors.textPrimary,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song.artist,
                    color = AppColors.textSecondary,
                    fontSize = 12.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                        .padding(vertical = 2.dp)
                )
            }

            Text(
                text = "${formatCompactNumber(song.stats.plays)} plays",
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Normal
            )

            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else AppColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SongRowItem(
    song: Song,
    isLiked: Boolean,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onArtistClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onPlay,
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AsyncImage(
                model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
                contentDescription = song.title,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = song.artist,
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                            .padding(vertical = 2.dp)
                    )
                    Text(
                        text = " • ${song.genre}",
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else AppColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ==========================================
// 2. ALBUMS VIEW CONTENT
// ==========================================

@Composable
private fun AlbumsListContent(
    albums: List<Album>,
    onSelectAlbum: (Album) -> Unit,
    onArtistClick: (Long) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Albums",
                    color = AppColors.textPrimary,
                    fontSize = 28.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Browse music projects from Feathered creators",
                    color = AppColors.textSecondary,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(albums, key = { it.name }) { album ->
                    Column(
                        modifier = Modifier
                            .width(170.dp)
                            .clickable { onSelectAlbum(album) }
                    ) {
                        AsyncImage(
                            model = album.cover,
                            contentDescription = album.name,
                            modifier = Modifier
                                .size(170.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(AppColors.bgCardElevated),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = album.name,
                            color = AppColors.textPrimary,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val albumUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                        Text(
                            text = album.artist,
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable(enabled = albumUploaderId > 0L) { onArtistClick(albumUploaderId) }
                                .padding(vertical = 2.dp)
                        )
                        Text(
                            text = "${album.totalTracks} songs",
                            color = AppColors.textMuted,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "All Projects",
                color = AppColors.textPrimary,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(albums, key = { "item_" + it.name }) { album ->
            Surface(
                onClick = { onSelectAlbum(album) },
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AsyncImage(
                        model = album.cover,
                        contentDescription = album.name,
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = album.name,
                            color = AppColors.textPrimary,
                            fontSize = 16.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                        val albumRowUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                        Text(
                            text = album.artist,
                            color = AppColors.textSecondary,
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clickable(enabled = albumRowUploaderId > 0L) { onArtistClick(albumRowUploaderId) }
                                .padding(vertical = 2.dp)
                        )
                        Text(
                            text = "${album.totalTracks} tracks",
                            color = AppColors.textMuted,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }

                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.textMuted
                    )
                }
            }
        }
    }
}

// ==========================================
// 3. ALBUM DETAIL VIEW CONTENT
// ==========================================

@Composable
private fun AlbumDetailContent(
    album: Album,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    onPlaySong: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onBackToAlbums: () -> Unit,
    onArtistClick: (Long) -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Banner (Flat Facebook Style)
        item {
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = if (AppColors.isLight) {
                                    listOf(AppColors.headerBg, AppColors.headerBgEnd)
                                } else {
                                    listOf(Color(0xFF0B1528), Color(0xFF070D1D))
                                }
                            )
                        )
                        .padding(16.dp)
                ) {
                    IconButton(
                        onClick = onBackToAlbums,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AppColors.headerIconBg)
                    ) {
                        Icon(
                            imageVector = FeatheredIcons.BackChevron,
                            contentDescription = "Back to Albums",
                            tint = AppColors.headerIconTint
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AsyncImage(
                            model = album.cover,
                            contentDescription = album.name,
                            modifier = Modifier
                                .size(110.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = album.name,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val albumDetailUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                            Text(
                                text = album.artist,
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 15.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clickable(enabled = albumDetailUploaderId > 0L) { onArtistClick(albumDetailUploaderId) }
                                    .padding(vertical = 2.dp)
                            )
                            Text(
                                text = "${album.totalTracks} songs",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = onPlayAll,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                            contentColor = if (AppColors.isLight) AppColors.primaryBlue else Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play All (${album.totalTracks})", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Track items
        itemsIndexed(album.songs, key = { _, s -> s.id }) { index, song ->
            val isCurrent = currentTrack?.id == song.id
            Surface(
                onClick = { onPlaySong(song) },
                color = if (isCurrent) AppColors.bgBlueTint else Color.Transparent,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "${index + 1}",
                        color = AppColors.textSecondary,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        modifier = Modifier.width(20.dp),
                        textAlign = TextAlign.Center
                    )

                    AsyncImage(
                        model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
                        contentDescription = song.title,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            color = AppColors.textPrimary,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            color = AppColors.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable(enabled = song.uploaderId > 0L) { onArtistClick(song.uploaderId) }
                                .padding(vertical = 2.dp)
                        )
                    }

                    Text(
                        text = song.duration,
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )

                    IconButton(onClick = { onToggleLikeSong(song) }) {
                        Icon(
                            imageVector = if ("music:${song.id}" in likedTrackKeys) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Like",
                            tint = if ("music:${song.id}" in likedTrackKeys) Color(0xFFFF4D8D) else AppColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

// ==========================================
// 4. CREATOR STUDIO DASHBOARD
// ==========================================

@Composable
private fun CreatorStudioDashboard(
    currentUser: User,
    userSongs: List<Song>,
    myTotalPlays: Long,
    trackPlays: Map<String, Long>,
    onOpenUpload: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onDeleteSong: (String) -> Unit
) {
    val totalLikes = remember(userSongs) {
        userSongs.sumOf { it.stats.likes }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Banner (Flat Facebook Style)
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Creator Studio",
                    color = AppColors.textPrimary,
                    fontSize = 26.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Upload your music and albums. Monitor your listener analytics.",
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = onOpenUpload,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.primaryBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Upload New Content", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }

        // Metrics Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricStatCard(
                    title = "Your Uploads",
                    value = "${userSongs.size}",
                    icon = Icons.Default.Upload,
                    iconTint = if (AppColors.isLight) Color(0xFF059669) else Color(0xFF45BD62),
                    modifier = Modifier.weight(1f)
                )

                MetricStatCard(
                    title = "Total Plays",
                    value = formatCompactNumber(myTotalPlays),
                    icon = Icons.Default.PlayCircle,
                    iconTint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF07E8F8),
                    modifier = Modifier.weight(1f)
                )

                MetricStatCard(
                    title = "Likes Received",
                    value = formatCompactNumber(totalLikes),
                    icon = Icons.Default.Favorite,
                    iconTint = Color(0xFFFF4D8D),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Catalog Header
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("Your Catalog", color = AppColors.textPrimary, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                Text("Manage your uploaded music tracks", color = AppColors.textSecondary, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
            }
        }

        if (userSongs.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No uploads yet. Tap 'Upload New Content' above to distribute your first song!",
                        color = AppColors.textMuted,
                        textAlign = TextAlign.Center,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        } else {
            items(userSongs, key = { it.id }) { song ->
                val plays = trackPlays["music:${song.id}"] ?: song.stats.plays
                Surface(
                    onClick = { onPlaySong(song) },
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER,
                            contentDescription = song.title,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, color = AppColors.textPrimary, fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            Text("${song.artist} • ${song.album}", color = AppColors.textSecondary, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("${formatCompactNumber(plays)} plays", color = AppColors.textPrimary, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            Text("${song.stats.likes} likes", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        }

                        IconButton(
                            onClick = { onDeleteSong(song.id) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = AppColors.dangerText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricStatCard(
    title: String,
    value: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.bgCard)
            .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, color = AppColors.textPrimary, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ==========================================
// 5. UPLOAD SONG STUDIO VIEW
// ==========================================

@Composable
private fun UploadSongStudio(
    currentUser: User,
    uploadProgress: Int?,
    uploadStatus: String?,
    onBack: () -> Unit,
    onSubmitUpload: (title: String, artist: String, genre: String, album: String, coverUrl: String, audioUrl: String) -> Unit,
    onPublishSingle: ((title: String, artist: String, genre: String, album: String, coverUri: Uri, audioUri: Uri) -> Unit)? = null,
    onPublishAlbum: ((albumTitle: String, artist: String, genre: String, sharedCoverUri: Uri, tracks: List<AlbumTrackInput>) -> Unit)? = null
) {
    var mode by remember { mutableStateOf("single") } // "single" vs "album"
    var artistName by remember { mutableStateOf(currentUser.name) }
    var genre by remember { mutableStateOf("Afrobeats") }
    var selectedCoverUri by remember { mutableStateOf<Uri?>(null) }
    var songTitle by remember { mutableStateOf("") }
    var singleAudioUri by remember { mutableStateOf<Uri?>(null) }
    var singleAudioName by remember { mutableStateOf<String?>(null) }

    // Album mode states
    var albumTitle by remember { mutableStateOf("") }
    var albumTracksList by remember { mutableStateOf(listOf<AlbumTrackInput>()) }
    var pendingTrackTitle by remember { mutableStateOf("") }
    var pendingTrackAudioUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrackAudioName by remember { mutableStateOf<String?>(null) }

    var formError by remember { mutableStateOf<String?>(null) }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedCoverUri = uri
            formError = null
        }
    }

    val singleAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            singleAudioUri = uri
            singleAudioName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track.mp3"
            formError = null
        }
    }

    val albumTrackAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingTrackAudioUri = uri
            pendingTrackAudioName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track.mp3"
            formError = null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppColors.bgCard)
                        .border(1.dp, AppColors.border, CircleShape)
                ) {
                    Icon(imageVector = FeatheredIcons.BackChevron, contentDescription = "Back", tint = AppColors.textPrimary)
                }

                Column {
                    Text("Creator Upload Studio", color = AppColors.textPrimary, fontSize = 22.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                    Text("Distribute high-fidelity singles or albums to F-Music", color = AppColors.textSecondary, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                }
            }
        }

        // Upload progress indicator if uploading
        if (uploadProgress != null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.bgCard)
                        .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(uploadStatus ?: "Uploading...", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            Text("$uploadProgress%", color = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8), fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { uploadProgress / 100f },
                            color = AppColors.primaryBlue,
                            trackColor = AppColors.bgChip,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Form Content (Flat Facebook Style)
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.bgCard)
                            .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                            .padding(4.dp)
                    ) {
                        Button(
                            onClick = {
                                mode = "single"
                                formError = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (mode == "single") AppColors.primaryBlue else Color.Transparent,
                                contentColor = if (mode == "single") Color.White else AppColors.textSecondary
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Single", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                mode = "album"
                                formError = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (mode == "album") AppColors.primaryBlue else Color.Transparent,
                                contentColor = if (mode == "album") Color.White else AppColors.textSecondary
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Album", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text("MAIN ARTIST NAME", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = artistName,
                        onValueChange = { artistName = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColors.textPrimary,
                            unfocusedTextColor = AppColors.textPrimary,
                            focusedContainerColor = AppColors.bgCard,
                            unfocusedContainerColor = AppColors.bgCard,
                            focusedBorderColor = AppColors.primaryBlue,
                            unfocusedBorderColor = AppColors.borderStrong
                        )
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text("GENRE / CATEGORY", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = genre,
                        onValueChange = { genre = it },
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                        placeholder = { Text("Afrobeats, Bongo Fleva, Amapiano, Hip Hop...", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColors.textPrimary,
                            unfocusedTextColor = AppColors.textPrimary,
                            focusedContainerColor = AppColors.bgCard,
                            unfocusedContainerColor = AppColors.bgCard,
                            focusedBorderColor = AppColors.primaryBlue,
                            unfocusedBorderColor = AppColors.borderStrong
                        )
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // MANDATORY COVER ARTWORK SECTION
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("COVER ARTWORK", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        Text("* MANDATORY", color = AppColors.dangerText, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    val uploadGreen = if (AppColors.isLight) Color(0xFF059669) else Color(0xFF10B981)
                    val uploadAccent = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF38BDF8)

                    if (selectedCoverUri != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.bgCard)
                                .border(1.dp, uploadGreen, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            AsyncImage(
                                model = selectedCoverUri,
                                contentDescription = "Cover preview",
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Artwork Ready", color = uploadGreen, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text("Will be auto-compressed to 900x900 WebP for optimal streaming", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = uploadAccent)
                                ) {
                                    Text("Change Artwork", fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.5.dp, AppColors.dangerText.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                .clickable {
                                    coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            color = AppColors.bgCard
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.dangerText.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AddPhotoAlternate,
                                        contentDescription = "Upload Cover",
                                        tint = AppColors.dangerText,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Upload Cover Artwork *",
                                    color = AppColors.textPrimary,
                                    fontSize = 14.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Cover photo is required to publish music on F-Music",
                                    color = AppColors.dangerText.copy(alpha = 0.9f),
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Normal,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    if (mode == "single") {
                        Text("SONG TITLE", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = songTitle,
                            onValueChange = {
                                songTitle = it
                                formError = null
                            },
                            textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                            placeholder = { Text("Enter track title...", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            )
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // MANDATORY AUDIO FILE SECTION
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("AUDIO FILE", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                            Text("* MANDATORY", color = AppColors.dangerText, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.height(8.dp))

                        if (singleAudioUri != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AppColors.bgCard)
                                    .border(1.dp, uploadGreen, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(uploadGreen.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Audiotrack,
                                        contentDescription = null,
                                        tint = uploadGreen,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Audio Track Attached", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        singleAudioName ?: "Selected audio file",
                                        color = AppColors.textSecondary,
                                        fontSize = 11.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { singleAudioPicker.launch("audio/*") },
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = uploadAccent)
                                ) {
                                    Text("Change", fontSize = 14.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                                }
                            }
                        } else {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.5.dp, uploadAccent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                    .clickable { singleAudioPicker.launch("audio/*") },
                                color = AppColors.bgCard
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(uploadAccent.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudUpload,
                                            contentDescription = null,
                                            tint = uploadAccent,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Select Audio File *", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Text("MP3, WAV, M4A or FLAC from device storage", color = AppColors.textSecondary, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                                    }
                                    Icon(imageVector = Icons.Default.ChevronRight, contentDescription = null, tint = AppColors.textMuted)
                                }
                            }
                        }
                    } else {
                        // ALBUM MODE
                        Text("ALBUM NAME", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = albumTitle,
                            onValueChange = {
                                albumTitle = it
                                formError = null
                            },
                            textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                            placeholder = { Text("Enter album name...", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedContainerColor = AppColors.bgCard,
                                unfocusedContainerColor = AppColors.bgCard,
                                focusedBorderColor = AppColors.primaryBlue,
                                unfocusedBorderColor = AppColors.borderStrong
                            )
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Text("TRACKS IN ALBUM (${albumTracksList.size})", color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(6.dp))

                        if (albumTracksList.isEmpty()) {
                            Text("No tracks added yet. Add at least one track below.", color = AppColors.textMuted, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        } else {
                            albumTracksList.forEachIndexed { idx, track ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(AppColors.bgCard)
                                        .border(1.dp, AppColors.border, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("${idx + 1}.", color = AppColors.primaryBlue, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text(track.title, color = AppColors.textPrimary, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = { albumTracksList = albumTracksList.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(imageVector = Icons.Default.Close, contentDescription = "Remove", tint = AppColors.dangerText, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Add Track to Album Box
                        Surface(
                            color = AppColors.bgCard,
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Add Track to Album", color = AppColors.textPrimary, fontSize = 13.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = pendingTrackTitle,
                                    onValueChange = { pendingTrackTitle = it },
                                    textStyle = LocalTextStyle.current.copy(fontFamily = InterFontFamily, fontWeight = FontWeight.Normal),
                                    placeholder = { Text("Track title...", color = AppColors.textMuted, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(8.dp),
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = AppColors.textPrimary,
                                        unfocusedTextColor = AppColors.textPrimary,
                                        focusedContainerColor = AppColors.bgInput,
                                        unfocusedContainerColor = AppColors.bgInput,
                                        focusedBorderColor = AppColors.primaryBlue,
                                        unfocusedBorderColor = AppColors.borderStrong
                                    )
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { albumTrackAudioPicker.launch("audio/*") },
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = if (pendingTrackAudioUri != null) uploadGreen else uploadAccent
                                        )
                                    ) {
                                        Icon(
                                            imageVector = if (pendingTrackAudioUri != null) Icons.Default.Check else Icons.Default.AudioFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (pendingTrackAudioUri != null) pendingTrackAudioName ?: "Audio Selected" else "Choose Audio *",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 12.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (pendingTrackTitle.isNotBlank() && pendingTrackAudioUri != null) {
                                                albumTracksList = albumTracksList + AlbumTrackInput(
                                                    title = pendingTrackTitle.trim(),
                                                    audioUri = pendingTrackAudioUri!!,
                                                    artist = artistName.trim().ifBlank { currentUser.name }
                                                )
                                                pendingTrackTitle = ""
                                                pendingTrackAudioUri = null
                                                pendingTrackAudioName = null
                                                formError = null
                                            } else {
                                                formError = "Please enter track title and select an audio file"
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryBlue, contentColor = Color.White)
                                    ) {
                                        Text("Add Track", fontFamily = InterFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Form error banner
                    if (formError != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Surface(
                            color = AppColors.dangerBg,
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.dangerText),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(imageVector = Icons.Default.ErrorOutline, contentDescription = null, tint = AppColors.dangerText, modifier = Modifier.size(18.dp))
                                Text(formError!!, color = AppColors.dangerText, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Button(
                        onClick = {
                            // STRICT VALIDATION: Cover Artwork is MANDATORY
                            if (selectedCoverUri == null) {
                                formError = "Cover artwork is mandatory! Please upload a cover image before publishing."
                                return@Button
                            }

                            if (mode == "single") {
                                if (songTitle.isBlank()) {
                                    formError = "Please enter a title for your single."
                                    return@Button
                                }
                                if (singleAudioUri == null) {
                                    formError = "Audio file is mandatory! Please attach an audio file."
                                    return@Button
                                }

                                if (onPublishSingle != null) {
                                    onPublishSingle(
                                        songTitle.trim(),
                                        artistName.trim().ifBlank { currentUser.name },
                                        genre.trim().ifBlank { "Afrobeats" },
                                        "Single",
                                        selectedCoverUri!!,
                                        singleAudioUri!!
                                    )
                                } else {
                                    onSubmitUpload(
                                        songTitle.trim(),
                                        artistName.trim().ifBlank { currentUser.name },
                                        genre.trim().ifBlank { "Afrobeats" },
                                        "Single",
                                        selectedCoverUri.toString(),
                                        singleAudioUri.toString()
                                    )
                                }
                            } else {
                                if (albumTitle.isBlank()) {
                                    formError = "Please enter a title for your album."
                                    return@Button
                                }
                                if (albumTracksList.isEmpty()) {
                                    formError = "Please add at least one track with audio to publish the album."
                                    return@Button
                                }

                                if (onPublishAlbum != null) {
                                    onPublishAlbum(
                                        albumTitle.trim(),
                                        artistName.trim().ifBlank { currentUser.name },
                                        genre.trim().ifBlank { "Afrobeats" },
                                        selectedCoverUri!!,
                                        albumTracksList
                                    )
                                } else {
                                    val firstTrack = albumTracksList.first()
                                    onSubmitUpload(
                                        firstTrack.title,
                                        artistName.trim().ifBlank { currentUser.name },
                                        genre.trim().ifBlank { "Afrobeats" },
                                        albumTitle.trim(),
                                        selectedCoverUri.toString(),
                                        firstTrack.audioUri.toString()
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.primaryBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (mode == "single") "Publish Single to F-Music" else "Publish Album (${albumTracksList.size} Tracks)",
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }

// ==========================================
// 6. ARTIST PROFILE RELEASES VIEW
// ==========================================

@Composable
private fun ArtistProfileReleasesContent(
    artistUser: User?,
    artistSongs: List<Song>,
    likedTrackKeys: Set<String>,
    onPlaySong: (Song) -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onBack: () -> Unit
) {
    val artistName = artistUser?.name ?: "Artist"
    val artistAvatar = artistUser?.profileImageUrl ?: "https://images.unsplash.com/photo-1514525253440-b393452e8d26?w=400"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                AsyncImage(
                    model = "https://images.unsplash.com/photo-1514525253440-b393452e8d26?w=1200",
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                )

                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(imageVector = FeatheredIcons.BackChevron, contentDescription = "Back", tint = Color.White)
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AsyncImage(
                        model = artistAvatar,
                        contentDescription = artistName,
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .border(3.dp, AppColors.bgScreen, CircleShape),
                        contentScale = ContentScale.Crop
                    )

                    Column {
                        Text(
                            text = artistName,
                            color = Color.White,
                            fontSize = 24.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${artistSongs.size} releases on F-Music",
                            color = Color(0xFFE2E8F0),
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Popular Releases",
                color = AppColors.textPrimary,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        itemsIndexed(artistSongs, key = { _, s -> s.id }) { index, song ->
            SongRankedListItem(
                index = index + 1,
                song = song,
                isLiked = "music:${song.id}" in likedTrackKeys,
                isCurrent = false,
                onPlay = { onPlaySong(song) },
                onToggleLike = { onToggleLikeSong(song) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

private fun formatCompactNumber(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fm", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fk", count / 1_000.0)
        else -> count.toString()
    }
}
