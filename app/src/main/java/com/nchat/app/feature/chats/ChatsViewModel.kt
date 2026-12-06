package com.nchat.app.feature.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nchat.app.data.model.Chat
import com.nchat.app.data.repository.ChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class ChatsUiState(
    val query: String = "",
    val chats: List<Chat> = emptyList(),
    val totalUnread: Int = 0,
    /** Set when the last refresh failed; the list then explains itself instead of looking empty. */
    val error: String? = null,
    /**
     * What each row says about encryption, by chat id: the lock, a changed security code that
     * has not been looked at, and "Not encrypted" for a preview the server could read. A chat
     * without an entry was never encrypted on this phone.
     */
    val marks: Map<String, ChatListMark> = emptyMap()
) {
    val isEmpty: Boolean get() = chats.isEmpty()
}

class ChatsViewModel(
    private val repository: ChatRepository
) : ViewModel() {

    private val query = MutableStateFlow("")

    // Heavy filter/sort/marks work runs on Default, not the Main thread that draws
    // each frame. On a KD7 with 100 chats, doing this on Main was a visible scroll hitch.
    val uiState: StateFlow<ChatsUiState> =
        combine(
            repository.chats,
            query,
            repository.syncError,
            repository.security,
            repository.groupEncryptedSince
        ) { chats, currentQuery, error, security, groupEncryptedSince ->
            // Off-main: filter/sort is the hot path during scroll + typing.
            kotlinx.coroutines.withContext(Dispatchers.Default) {
                val directOnly = chats.filterNot { it.isGroup }
                val visible = directOnly
                    .filter { chat ->
                        currentQuery.isBlank() ||
                            chat.title.contains(currentQuery, ignoreCase = true) ||
                            chat.lastMessage.contains(currentQuery, ignoreCase = true)
                    }
                    .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.lastMessageAt })
                ChatsUiState(
                    query = currentQuery,
                    chats = visible,
                    totalUnread = directOnly.sumOf { it.unreadCount },
                    error = error,
                    marks = visible
                        .associate { chat -> chat.id to chatListMark(chat, security[chat.id], groupEncryptedSince[chat.id]) }
                        .filterValues { mark -> mark.lock != ChatLock.None }
                )
            }
        }.flowOn(Dispatchers.Default).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ChatsUiState()
        )

    fun onQueryChange(value: String) {
        query.value = value
    }

    fun retry() = repository.refresh()

    fun markRead(chatId: String) = repository.markRead(chatId)

    fun togglePin(chatId: String, pinned: Boolean) = repository.setPinned(chatId, pinned)

    fun toggleMute(chatId: String, muted: Boolean) = repository.setMuted(chatId, muted)

    fun deleteChat(chatId: String) = repository.deleteChat(chatId)

    companion object {
        fun factory(repository: ChatRepository) = viewModelFactory {
            initializer { ChatsViewModel(repository) }
        }
    }
}
