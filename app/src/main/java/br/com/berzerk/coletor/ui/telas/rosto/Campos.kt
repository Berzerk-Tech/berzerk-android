package br.com.berzerk.coletor.ui.telas.rosto

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import br.com.berzerk.coletor.ui.theme.Borda
import br.com.berzerk.coletor.ui.theme.Cartao as CorCartao
import br.com.berzerk.coletor.ui.theme.Texto

/** Cores dos campos de texto das telas de rosto (as mesmas do `CampoBusca`). */
@Composable
fun coresDoCampo() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = CorCartao, unfocusedContainerColor = CorCartao,
    focusedBorderColor = Texto, unfocusedBorderColor = Borda,
    focusedTextColor = Texto, unfocusedTextColor = Texto, cursorColor = Texto,
)
