package com.arvqa.novelreader.books

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.arvqa.novelreader.R
import com.arvqa.novelreader.data.Book
import com.arvqa.novelreader.data.BookCategory
import com.arvqa.novelreader.data.BookCategoryLink
import com.arvqa.novelreader.library.ReadingStatus

/** The [books] with [status] that are in the category with id [category]. Null means any. */
internal fun chosen(books: List<Book>, links: List<BookCategoryLink>, status: ReadingStatus?, category: Long?): List<Book> {
    val inCategory = links.filter { it.categoryId == category }.map { it.bookId }.toSet()
    return books.filter { (status == null || ReadingStatus.from(it.status) == status) && (category == null || it.id in inCategory) }
}

/** The reading status and the categories of [book]. */
@Composable
fun OrganiseDialog(book: Book, categories: List<BookCategory>, links: List<BookCategoryLink>, library: BookLibrary, onDismiss: () -> Unit) {
    val mine = links.filter { it.bookId == book.id }.map { it.categoryId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(book.title, maxLines = 2) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingStatus.entries.forEach { status ->
                        FilterChip(
                            selected = ReadingStatus.from(book.status) == status,
                            onClick = { library.edit { dao.setStatus(book.id, status.name) } },
                            label = { Text(status.label) },
                        )
                    }
                }
                Text("Categories", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                categories.forEach { category ->
                    val link = BookCategoryLink(book.id, category.id)
                    fun change(into: Boolean) = library.edit { if (into) shelf.link(link) else shelf.unlink(book.id, category.id) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { change(category.id !in mine) },
                    ) {
                        Checkbox(checked = category.id in mine, onCheckedChange = ::change)
                        Text(category.name)
                    }
                }
                NewCategory(library)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

/** Renames, deletes and adds categories. */
@Composable
fun CategoriesDialog(categories: List<BookCategory>, library: BookLibrary, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<Long?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categories") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                categories.forEach { category ->
                    if (renaming == category.id) {
                        NameField(category.name, "Rename") { name ->
                            library.edit { shelf.renameCategory(category.id, name) }
                            renaming = null
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(category.name, modifier = Modifier.weight(1f))
                            TextButton(onClick = { renaming = category.id }) { Text("Rename") }
                            // The books stay in the library.
                            IconButton(onClick = { library.edit { shelf.deleteCategory(category.id) } }) {
                                Icon(painterResource(R.drawable.ic_close), contentDescription = "Delete ${category.name}")
                            }
                        }
                    }
                }
                NewCategory(library)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun NewCategory(library: BookLibrary) {
    NameField("", "Add") { name -> library.edit { shelf.addCategory(BookCategory(name = name)) } }
}

/** A field for a category's name, with a button named [action], which empties it. */
@Composable
private fun NameField(start: String, action: String, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(start) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Category name") }, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(
            onClick = {
                onDone(name.trim())
                name = ""
            },
            enabled = name.isNotBlank(),
        ) { Text(action) }
    }
}
