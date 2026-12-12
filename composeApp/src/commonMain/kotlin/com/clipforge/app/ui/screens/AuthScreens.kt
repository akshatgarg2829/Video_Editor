package com.clipforge.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.theme.CfBrush
import com.clipforge.app.theme.CfColors
import com.clipforge.app.ui.components.PrimaryButton
import com.clipforge.app.ui.components.ScreenColumn
import com.clipforge.app.ui.components.SecondaryButton

@Composable
fun OnboardingScreen(onGetStarted: () -> Unit, onHaveAccount: () -> Unit) {
    ScreenColumn(scrollable = false, spacing = 24.dp) {
        OnboardingHero()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Edit like a pro.\nIn minutes, with AI.", style = MaterialTheme.typography.displaySmall)
            Text(
                "Upload raw footage, tell the AI what you need — YouTube videos, Shorts or gaming montages — and get a ready-to-post edit.",
                style = MaterialTheme.typography.bodyLarge,
                color = CfColors.TextSecondary,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(24.dp).height(8.dp).clip(CircleShape).background(CfColors.Primary))
            Box(Modifier.size(8.dp).clip(CircleShape).background(CfColors.Border))
            Box(Modifier.size(8.dp).clip(CircleShape).background(CfColors.Border))
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PrimaryButton("Get started", onGetStarted)
            Text(
                "I already have an account",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onHaveAccount)
                    .padding(vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun OnboardingHero() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.radialGradient(listOf(CfColors.Primary.copy(alpha = 0.5f), Color.Transparent)),
            ),
    ) {
        // Mock video card
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 30.dp)
                .size(width = 190.dp, height = 236.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2B1F6B), Color(0xFF6B1F45))))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }
        // Mock timeline
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(70 to CfColors.Primary, 40 to CfColors.Cyan, 90 to CfColors.Accent, 56 to CfColors.Lime).forEach { (w, c) ->
                Box(Modifier.width(w.dp).height(30.dp).clip(RoundedCornerShape(8.dp)).background(c))
            }
        }
        FeatureChip("Silences removed", Icons.Rounded.ContentCut, CfColors.Cyan, Modifier.align(Alignment.TopStart).offset(4.dp, 60.dp))
        FeatureChip("Auto captions", Icons.Rounded.ClosedCaption, CfColors.Lime, Modifier.align(Alignment.TopEnd).offset((-4).dp, 140.dp))
        FeatureChip("9:16 Shorts", Icons.Rounded.Smartphone, CfColors.Accent, Modifier.align(Alignment.TopStart).offset(12.dp, 222.dp))
    }
}

@Composable
private fun FeatureChip(text: String, icon: ImageVector, color: Color, modifier: Modifier) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(CfColors.Elevated)
            .border(1.dp, color.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun LoginScreen(onLoggedIn: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    ScreenColumn(spacing = 20.dp) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(CfBrush.BrandDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Welcome back", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp))
            Text("Log in to keep creating with Clipforge AI.", style = MaterialTheme.typography.bodyLarge, color = CfColors.TextSecondary)
        }
        AuthField(
            label = "Email",
            value = email,
            onValueChange = { email = it },
            placeholder = "you@example.com",
            icon = Icons.Rounded.Email,
            keyboardType = KeyboardType.Email,
        )
        AuthField(
            label = "Password",
            value = password,
            onValueChange = { password = it },
            placeholder = "Your password",
            icon = Icons.Rounded.Lock,
            keyboardType = KeyboardType.Password,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (showPassword) "Hide password" else "Show password",
                        tint = CfColors.TextSecondary,
                    )
                }
            },
        )
        Text(
            "Forgot password?",
            color = CfColors.PrimaryText,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.align(Alignment.End).clickable(role = Role.Button) { /* TODO: reset flow */ },
        )
        // TODO: replace with real authentication (e.g. Firebase Auth or Supabase).
        PrimaryButton("Log in", onLoggedIn)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(CfColors.Border))
            Text("or continue with", style = MaterialTheme.typography.bodySmall, color = CfColors.TextTertiary, modifier = Modifier.padding(horizontal = 12.dp))
            Box(Modifier.weight(1f).height(1.dp).background(CfColors.Border))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("Google", onLoggedIn, Modifier.weight(1f))
            SecondaryButton("Apple", onLoggedIn, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
            Text("Don't have an account? ", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp), color = CfColors.TextSecondary)
            Text(
                "Sign up",
                color = CfColors.PrimaryText,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.clickable(role = Role.Button) { /* TODO: sign-up flow */ },
            )
        }
    }
}

@Composable
private fun AuthField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    icon: ImageVector,
    keyboardType: KeyboardType,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = CfColors.TextSecondary)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text(placeholder, color = CfColors.TextTertiary) },
            leadingIcon = { Icon(icon, contentDescription = null, tint = CfColors.TextSecondary) },
            trailingIcon = trailing,
            visualTransformation = visualTransformation,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = CfColors.Surface,
                unfocusedContainerColor = CfColors.Surface,
                focusedBorderColor = CfColors.Primary,
                unfocusedBorderColor = CfColors.Border,
                focusedTextColor = CfColors.TextPrimary,
                unfocusedTextColor = CfColors.TextPrimary,
                cursorColor = CfColors.Primary,
            ),
        )
    }
}
