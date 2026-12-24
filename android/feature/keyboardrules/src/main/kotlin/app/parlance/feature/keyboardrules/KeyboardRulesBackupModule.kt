package app.parlance.feature.keyboardrules

import app.parlance.core.backupparts.BackupPart
import app.parlance.core.backupparts.StoredPart
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import app.parlance.core.keyboardprefs.KeyboardPolicyCodec
import app.parlance.core.keyboardprefs.KeyboardPolicyDecodeResult
import app.parlance.core.keyboardprefs.KeyboardPolicyRules

@Module
@InstallIn(SingletonComponent::class)
internal object KeyboardRulesBackupModule {
    @Provides
    @IntoSet
    fun part(store: KeyboardRulesRepository): BackupPart = StoredPart<KeyboardPolicyRules>(
        id = "keyboardrules",
        read = store::load,
        empty = { it.isEmpty },
        encode = KeyboardPolicyCodec::encode,
        decode = { (KeyboardPolicyCodec.decode(it) as KeyboardPolicyDecodeResult.Success).rules },
        save = store::save,
    )
}
