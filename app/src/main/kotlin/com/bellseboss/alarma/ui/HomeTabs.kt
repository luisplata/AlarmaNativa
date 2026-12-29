package com.bellseboss.alarma.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.bellseboss.alarma.R

/**
 * Pestañas de la pantalla de inicio: alarmas y temporalizador. La pestaña visible la decide
 * [Screen.Home.tab]; tocar la otra avisa con [onSelectTab].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTabs(
    selectedTab: HomeTab,
    onSelectTab: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryTabRow(
        selectedTabIndex = selectedTab.ordinal,
        modifier = modifier,
    ) {
        Tab(
            selected = selectedTab == HomeTab.ALARMS,
            onClick = { onSelectTab(HomeTab.ALARMS) },
            text = { Text(stringResource(R.string.tab_alarms)) },
        )
        Tab(
            selected = selectedTab == HomeTab.TIMER,
            onClick = { onSelectTab(HomeTab.TIMER) },
            text = { Text(stringResource(R.string.tab_timer)) },
        )
    }
}
