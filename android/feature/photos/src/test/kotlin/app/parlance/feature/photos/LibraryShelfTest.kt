package app.parlance.feature.photos

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the photo editor and the camera add, in real encrypted files. TEST DATA: the pictures are generated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryShelfTest {
    private val world = PhotosTestWorld()

    @Test
    fun aCameraShotIsFiledUnderEverydayWithPhotosClosed() = runBlocking {
        assertTrue(LibraryShelf(world.store()).add(generatedPhoto(1)))

        val saved = world.store().load()!!
        val photo = saved.library.photos(EVERYDAY).single()
        assertNotNull(photo.ref.takenAtMillis)
        assertNotNull(saved.checks[photo.ref.id])
        assertNotNull(LibraryShelf(world.store()).photo(photo.ref.id))
        assertEquals(2, world.photoFiles().size)
    }

    @Test
    fun anEditGoesBesideItsPhotoWhilePhotosIsOpenAndNeitherIsLost() {
        val store = world.store()
        val model = world.viewModel(store)
        model.open()
        model.add(TRAVEL, listOf(world.photo(1)))
        val original = model.idsIn(TRAVEL).single()
        model.onSelect(original, TRAVEL)

        assertTrue(runBlocking { LibraryShelf(store).add(generatedPhoto(2), editOf = original) })

        val both = model.idsIn(TRAVEL)
        assertEquals(2, both.size)
        assertEquals("The edit shows in its photo's place", both.last(), model.selected?.id)
        // Something he changes afterward doesn't save over it.
        model.onFavorite(original)
        assertEquals(both, runBlocking { world.store().load() }!!.library.photos(TRAVEL).map { it.ref.id })
        // Removing the edit leaves the photo it came from.
        model.onRemove()
        assertEquals(listOf(original), model.idsIn(TRAVEL))
    }

    @Test
    fun aFullOrLockedLibraryTakesNothingAndKeepsNoFiles() = runBlocking {
        val shelf = LibraryShelf(world.store())
        val room = world.store().load()!!.library.roomIn(EVERYDAY)
        repeat(room) { assertTrue(shelf.add(generatedPhoto(it))) }
        assertFalse(shelf.add(generatedPhoto(100)))
        assertEquals(room * 2, world.photoFiles().size)

        assertTrue(File(world.folder, "key.bin").delete())
        assertFalse(LibraryShelf(world.store()).add(generatedPhoto(101)))
        assertEquals(room * 2, world.photoFiles().size)
    }
}
