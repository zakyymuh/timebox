package dev.zakyymuh.cut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zakyymuh.timebox.ui.theme.Fresh

/** Start a new video, or go back to the one in progress. Drafts come in batch 3. */
@Composable
fun HomeScreen(hasEdit: Boolean, onNew: () -> Unit, onContinue: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Fresh.Page).safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("CUT", color = Fresh.Ink, fontWeight = FontWeight.Black, fontSize = 56.sp)
        Text(
            "Clips in, one 9:16 video out.",
            color = Fresh.InkSoft,
            modifier = Modifier.padding(top = 4.dp, bottom = 40.dp),
        )
        Button(
            onClick = onNew,
            colors = ButtonDefaults.buttonColors(containerColor = Fresh.Green, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("New video", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
        if (hasEdit) {
            OutlinedButton(onClick = onContinue, modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 8.dp)) {
                Text("Continue editing", color = Fresh.Ink, fontSize = 17.sp)
            }
        }
    }
}
