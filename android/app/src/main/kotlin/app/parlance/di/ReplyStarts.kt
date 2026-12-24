package app.parlance.di

import android.content.Context
import app.parlance.feature.reply.ReplyStart
import app.parlance.feature.reply.SharedConversationInbox
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ReplyStartEntryPoint {
    fun sharedConversationInbox(): SharedConversationInbox
}

/** Hands the reply screen who or what to start with, in memory only: navigation state is saved, and people must not be. */
internal fun Context.deliverReplyStart(start: ReplyStart) {
    EntryPointAccessors.fromApplication(applicationContext, ReplyStartEntryPoint::class.java)
        .sharedConversationInbox().deliverStart(start)
}
