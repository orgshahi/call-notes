package ir.shahi.callnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ir.shahi.callnotes.ui.calls.CallsScreen
import ir.shahi.callnotes.ui.note.NoteScreen

object Routes {
    const val CALLS = "calls"
    const val NOTE = "note?callId={callId}&noteId={noteId}&phone={phone}"

    fun noteForCall(callId: Long) = "note?callId=$callId&noteId=-1&phone="
    fun editNote(noteId: Long) = "note?callId=-1&noteId=$noteId&phone="
    fun manualNote(phone: String = "") = "note?callId=-1&noteId=-1&phone=$phone"
}

@Composable
fun AppNavigation(pendingCallId: Long?, onPendingConsumed: () -> Unit) {
    val nav = rememberNavController()

    LaunchedEffect(pendingCallId) {
        if (pendingCallId != null) {
            nav.navigate(Routes.noteForCall(pendingCallId)) { launchSingleTop = true }
            onPendingConsumed()
        }
    }

    NavHost(navController = nav, startDestination = Routes.CALLS) {
        composable(Routes.CALLS) {
            CallsScreen(
                onOpenCall = { nav.navigate(Routes.noteForCall(it)) },
                onOpenNote = { nav.navigate(Routes.editNote(it)) },
                onManualNote = { nav.navigate(Routes.manualNote()) },
            )
        }
        composable(
            Routes.NOTE,
            arguments = listOf(
                navArgument("callId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("noteId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("phone") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            NoteScreen(
                onDone = { if (!nav.popBackStack()) nav.navigate(Routes.CALLS) },
                onEditNote = { nav.navigate(Routes.editNote(it)) },
            )
        }
    }
}
