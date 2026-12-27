package com.maxrave.data.repository

import com.maxrave.data.db.LocalDataSource
import com.maxrave.data.extension.getFullDataFromDB
import com.maxrave.domain.data.entities.EpisodeEntity
import com.maxrave.domain.data.entities.PodcastWithEpisodes
import com.maxrave.domain.data.entities.PodcastsEntity
import com.maxrave.domain.data.model.podcast.PodcastBrowse
import com.maxrave.domain.repository.PodcastRepository
import com.maxrave.domain.utils.Resource
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

internal class PodcastRepositoryImpl(
    private val localDataSource: LocalDataSource,
) : PodcastRepository {
    override suspend fun updatePodcastMetadata(item: PodcastsEntity) = withContext(Dispatchers.IO) { localDataSource.updatePodcastMetadata(item) }

    override fun getPodcastData(podcastId: String): Flow<Resource<PodcastBrowse>> =
        flow {
            emit(Resource.Error<PodcastBrowse>("Online podcast discovery is disabled. Import podcast episodes to the local library from the companion app."))
        }

    override fun insertPodcast(podcastsEntity: PodcastsEntity) =
        flow {
            emit(localDataSource.insertPodcast(podcastsEntity))
        }.flowOn(Dispatchers.IO)

    override fun insertEpisodes(episodes: List<EpisodeEntity>) =
        flow {
            emit(localDataSource.insertEpisodes(episodes))
        }.flowOn(Dispatchers.IO)

    override fun getPodcastWithEpisodes(podcastId: String): Flow<PodcastWithEpisodes?> =
        flow {
            emit(localDataSource.getPodcastWithEpisodes(podcastId))
        }.flowOn(Dispatchers.IO)

    override fun getAllPodcasts(limit: Int): Flow<List<PodcastsEntity>> =
        flow {
            emit(localDataSource.getAllPodcasts(limit))
        }.flowOn(Dispatchers.IO)

    override fun getAllPodcastWithEpisodes(): Flow<List<PodcastWithEpisodes>> =
        flow {
            emit(
                getFullDataFromDB { limit, offset ->
                    localDataSource.getAllPodcastWithEpisodes(limit, offset)
                }
            )
        }.flowOn(Dispatchers.IO)

    override fun getPodcast(podcastId: String): Flow<PodcastsEntity?> =
        flow {
            emit(localDataSource.getPodcast(podcastId))
        }.flowOn(Dispatchers.IO)

    override fun getEpisode(videoId: String): Flow<EpisodeEntity?> =
        flow {
            emit(localDataSource.getEpisode(videoId))
        }.flowOn(Dispatchers.IO)

    override fun deletePodcast(podcastId: String) =
        flow {
            emit(localDataSource.deletePodcast(podcastId))
        }.flowOn(Dispatchers.IO)

    override fun favoritePodcast(
        podcastId: String,
        favorite: Boolean,
    ) = flow {
        val changed = localDataSource.favoritePodcast(podcastId, favorite)
        if (changed) com.maxrave.common.LocalLibraryEdits.changed("podcasts", podcastId, favorite)
        emit(changed)
    }.flowOn(Dispatchers.IO)

    override fun getPodcastEpisodes(podcastId: String): Flow<List<EpisodeEntity>> =
        flow {
            emit(
                getFullDataFromDB { limit, offset ->
                    localDataSource.getPodcastEpisodes(podcastId, limit, offset)
                }
            )
        }.flowOn(Dispatchers.IO)

    override fun getFavoritePodcasts(): Flow<List<PodcastsEntity>> =
        flow {
            emit(
                getFullDataFromDB { limit, offset ->
                    localDataSource.getFavoritePodcasts(limit, offset)
                }
            )
        }.flowOn(Dispatchers.IO)

    override fun updatePodcastInLibraryNow(id: String) =
        flow {
            emit(localDataSource.updatePodcastInLibraryNow(id))
        }.flowOn(Dispatchers.IO)
}