package com.clipforge.app.ui.components

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipforge.app.navigation.Tab
import com.clipforge.app.strings.Strings
import com.clipforge.app.ui.theme.CfBrush
import com.clipforge.app.ui.theme.CfColors

private fun Tab.icon(): ImageVector = when (this) {
    Tab.Home -> Icons.Rounded.Home
    Tab.Projects -> Icons.Rounded.Folder
    Tab.Reports -> Icons.Rounded.BarChart
    Tab.Profile -> Icons.Rounded.Person
}

@Composable
fun BottomNavBar(current: Tab, onSelect: (Tab) -> Unit, onCreate: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(CfColors.Surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(CfColors.Border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(Tab.Home, current, onSelect)
            NavItem(Tab.Projects, current, onSelect)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .shadow(16.dp, RoundedCornerShape(18.dp), ambientColor = CfColors.Primary, spotColor = CfColors.Primary)
                    .pressable(RoundedCornerShape(18.dp), onClickLabel = Strings.Common.NEW_PROJECT, pressedScale = 0.9f, haptic = HapticFeedbackType.ContextClick, onClick = onCreate)
                    .background(CfBrush.BrandDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = Strings.Common.NEW_PROJECT, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            NavItem(Tab.Reports, current, onSelect)
            NavItem(Tab.Profile, current, onSelect)
        }
    }
}

@Composable
private fun NavItem(tab: Tab, current: Tab, onSelect: (Tab) -> Unit) {
    val on = tab == current
    val color by animatedColor(if (on) CfColors.PrimaryText else CfColors.TextSecondary)
    Column(
        modifier = Modifier
            .widthIn(min = 52.dp)
            .pressable(RoundedCornerShape(12.dp), role = Role.Tab, pressedScale = 0.9f, haptic = if (on) null else HapticFeedbackType.SegmentTick) { onSelect(tab) }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tab.icon(), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(tab.name, color = color, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
    }
}

/** Screen body + bottom navigation, used by the four tab screens. */
@Composable
fun TabScaffold(
    current: Tab,
    onSelect: (Tab) -> Unit,
    onCreate: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        BottomNavBar(current, onSelect, onCreate)
    }
}
