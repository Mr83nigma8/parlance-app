package app.parlance.feature.photos.di

import android.content.Context
import app.parlance.core.common.PhotoShelf
import app.parlance.core.gateway.GeminiService
import app.parlance.core.gateway.PhotoRater
import app.parlance.feature.photos.LibraryShelf
import app.parlance.feature.photos.MediaStorePhonePhotos
import app.parlance.feature.photos.MediaStorePhotoGallery
import app.parlance.feature.photos.PhonePhotos
import app.parlance.feature.photos.PhotoGallery
import app.parlance.feature.photos.PhotoStore
import app.parlance.feature.photos.phonePhotoStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** What the photos screen needs from the phone, and the app's one Gemini client, with its daily cap. */
@Module
@InstallIn(SingletonComponent::class)
object PhotosModule {
    @Provides
    fun providePhotoRater(service: GeminiService): PhotoRater = service

    @Provides
    @Singleton
    fun providePhotoStore(@ApplicationContext context: Context): PhotoStore = phonePhotoStore(context)

    /** The photo editor and the camera add to the same library. */
    @Provides
    fun providePhotoShelf(store: PhotoStore): PhotoShelf = LibraryShelf(store)

    @Provides
    fun providePhonePhotos(@ApplicationContext context: Context): PhonePhotos = MediaStorePhonePhotos(context)

    @Provides
    fun providePhotoGallery(@ApplicationContext context: Context): PhotoGallery = MediaStorePhotoGallery(context)
}
