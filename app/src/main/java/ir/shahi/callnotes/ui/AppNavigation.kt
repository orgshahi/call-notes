package ir.shahi.callnotes.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ir.shahi.callnotes.ui.callbacks.CallbacksScreen
import ir.shahi.callnotes.ui.calls.CallsScreen
import ir.shahi.callnotes.ui.diagnostics.DiagnosticsScreen
import ir.shahi.callnotes.ui.note.NoteScreen
import ir.shahi.callnotes.ui.settings.SettingsScreen
import ir.shahi.callnotes.ui.followups.FollowUpsScreen
import ir.shahi.callnotes.ui.person.PersonScreen
import ir.shahi.callnotes.ui.report.ReportScreen
import ir.shahi.callnotes.ui.search.SearchScreen

object Routes {
    const val CALLS = "calls"
    const val CALLBACKS = "callbacks"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
    const val NOTE = "note?callId={callId}&noteId={noteId}&phone={phone}"
    const val FOLLOW_UPS = "followups"
    const val SEARCH = "search"
    const val REPORT = "report?range={range}"
    const val PERSON = "person?phone={phone}"

    fun noteForCall(callId: Long) = "note?callId=$callId&noteId=-1&phone="
    fun editNote(noteId: Long) = "note?callId=-1&noteId=$noteId&phone="
    fun manualNote(phone: String = "") = "note?callId=-1&noteId=-1&phone=${Uri.encode(phone)}"
    fun report(range: String) = "report?range=$range"
    fun person(phone: String) = "person?phone=${Uri.encode(phone)}"
}

@Composable
fun AppNavigation(pendingRoute: String?, onPendingConsumed: () -> Unit) {
    val nav = rememberNavController()

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            nav.navigate(pendingRoute) { launchSingleTop = true }
            onPendingConsumed()
        }
    }

    val back: () -> Unit = { if (!nav.popBackStack()) nav.navigate(Routes.CALLS) }

    NavHost(navController = nav, startDestination = Routes.CALLS) {
        composable(Routes.CALLS) {
            CallsScreen(
                onOpenCall = { nav.navigate(Routes.noteForCall(it)) },
                onOpenNote = { nav.navigate(Routes.editNote(it)) },
                onManualNote = { nav.navigate(Routes.manualNote()) },
                onOpenCallbacks = { nav.navigate(Routes.CALLBACKS) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onOpenSearch = { nav.navigate(Routes.SEARCH) },
                onOpenReport = { nav.navigate(Routes.report("TODAY")) },
                onOpenFollowUps = { nav.navigate(Routes.FOLLOW_UPS) },
                onOpenPerson = { nav.navigate(Routes.person(it)) },
            )
        }
        composable(Routes.FOLLOW_UPS) {
            FollowUpsScreen(onBack = back, onOpenNote = { nav.navigate(Routes.editNote(it)) })
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                onBack = back,
                onOpenPerson = { nav.navigate(Routes.person(it)) },
                onOpenNote = { nav.navigate(Routes.editNote(it)) },
            )
        }
        composable(
            Routes.REPORT,
            arguments = listOf(navArgument("range") { type = NavType.StringType; defaultValue = "TODAY" }),
        ) {
            ReportScreen(
                onBack = back,
                onOpenCall = { nav.navigate(Routes.noteForCall(it)) },
                onOpenNote = { nav.navigate(Routes.editNote(it)) },
                onOpenPerson = { nav.navigate(Routes.person(it)) },
                onManualNote = { nav.navigate(Routes.manualNote(it)) },
            )
        }
        composable(
            Routes.PERSON,
            arguments = listOf(navArgument("phone") { type = NavType.StringType; defaultValue = "" }),
        ) {
            PersonScreen(
                onBack = back,
                onOpenCall = { nav.navigate(Routes.noteForCall(it)) },
                onOpenNote = { nav.navigate(Routes.editNote(it)) },
                onNewNote = { nav.navigate(Routes.manualNote(it)) },
            )
        }
        composable(Routes.CALLBACKS) { CallbacksScreen(onBack = back) }
        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = back, onOpenDiagnostics = { nav.navigate(Routes.DIAGNOSTICS) })
        }
        composable(Routes.DIAGNOSTICS) { DiagnosticsScreen(onBack = back) }
        composable(
            Routes.NOTE,
            arguments = listOf(
                navArgument("callId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("noteId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("phone") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            NoteScreen(
                onDone = back,
                onEditNote = { nav.navigate(Routes.editNote(it)) },
                onOpenPerson = { nav.navigate(Routes.person(it)) },
            )
        }
    }
}
