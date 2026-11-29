package app.amisles.hanime.feature.settings

import androidx.lifecycle.ViewModel
import app.amisles.hanime.domain.repository.ContentFilterSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

@HiltViewModel
class BlockedAuthorsViewModel @Inject constructor(
    private val contentFilter: ContentFilterSettings
) : ViewModel() {

    val blockedAuthors: StateFlow<Set<String>> = contentFilter.blockedAuthorsFlow

    fun unblock(author: String) {
        contentFilter.unblockAuthor(author)
    }
}
