package app.ocmobile.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shown when the user tries to keep talking in a deleted chat. The deleted
 * conversation stays on screen for reading, but sending/voice never resurrects
 * it: a brand-new clean chat is the only way to continue.
 */
@Composable
fun DeletedChatDialog(onCreate: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chat excluído", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Este chat foi excluído e não dá para continuar a conversa nele. " +
                    "Crie outro chat para começar uma nova conversa.",
                fontSize = 16.sp, lineHeight = 22.sp,
            )
        },
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                Button(
                    onClick = onCreate,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White, contentColor = Color.Black,
                    ),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Criar e Conversar", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Agora não") }
        },
    )
}
