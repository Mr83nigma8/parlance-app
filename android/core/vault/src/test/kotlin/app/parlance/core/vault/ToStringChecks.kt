package app.parlance.core.vault

import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile
import org.junit.Assert.assertFalse

/** Checks that an object's toString() shows nothing but IDs. */
internal object ToStringCheck {
    private val UUID_TEXT = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

    /** Values this short can't be told apart from ordinary text, such as a small number. */
    private const val MIN_CHECKED_LENGTH = 4

    /**
     * Fails if [instance]'s toString() contains the value of any of its fields other than an ID:
     * names, handles, notes, facts, dates, labels and flags must all stay out of logs.
     */
    fun assertShowsOnlyIds(instance: Any) {
        val shown = instance.toString()
        var type: Class<*>? = instance.javaClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (Modifier.isStatic(field.modifiers) || field.isSynthetic) continue
                field.isAccessible = true
                val text = field.get(instance)?.toString() ?: continue
                if (text.length < MIN_CHECKED_LENGTH || UUID_TEXT.matches(text)) continue
                assertFalse(
                    "${instance.javaClass.simpleName}.toString() shows its ${field.name} field",
                    shown.contains(text),
                )
            }
            type = type.superclass
        }
    }
}

/** Finds the classes compiled into a package, so a new class can't skip the toString() check. */
internal object TopLevelClasses {
    /**
     * The top-level classes in [anchor]'s package, read from wherever [anchor] was loaded (a
     * classes folder or a jar). Nested classes, enums, interfaces and Kotlin file classes (`…Kt`)
     * are left out.
     */
    fun inPackageOf(anchor: Class<*>): Set<Class<*>> {
        val packageName = anchor.name.substringBeforeLast('.')
        val packagePath = packageName.replace('.', '/')
        val root = File(anchor.protectionDomain.codeSource.location.toURI())
        val fileNames = if (root.isDirectory) {
            File(root, packagePath).list().orEmpty().toList()
        } else {
            JarFile(root).use { jar ->
                jar.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("$packagePath/") && '/' !in it.removePrefix("$packagePath/") }
                    .map { it.substringAfterLast('/') }
                    .toList()
            }
        }
        return fileNames.asSequence()
            .filter { it.endsWith(".class") && '$' !in it }
            .map { Class.forName("$packageName.${it.removeSuffix(".class")}") }
            .filterNot { it.isEnum || it.isInterface || it.isAnnotation || it.simpleName.endsWith("Kt") }
            .toSet()
    }
}
