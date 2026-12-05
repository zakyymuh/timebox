package dev.zakyymuh.timebox.ui

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import dev.zakyymuh.timebox.ui.pages.HomePages
import dev.zakyymuh.timebox.ui.pages.Page
import dev.zakyymuh.timebox.ui.pages.rememberPages
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.zakyymuh.timebox.ServiceLocator
import dev.zakyymuh.timebox.ui.common.go
import dev.zakyymuh.timebox.ui.common.ifResumed
import dev.zakyymuh.timebox.ui.collection.CollectionScreen
import dev.zakyymuh.timebox.ui.collection.CollectionViewModel
import dev.zakyymuh.timebox.ui.collection.DexDetailScreen
import dev.zakyymuh.timebox.ui.collection.DexDetailViewModel
import dev.zakyymuh.timebox.ui.collection.DexEditScreen
import dev.zakyymuh.timebox.ui.collection.DexEditViewModel
import dev.zakyymuh.timebox.ui.dashboard.DashboardScreen
import dev.zakyymuh.timebox.ui.sales.SalesScreen
import dev.zakyymuh.timebox.ui.sales.SalesViewModel
import dev.zakyymuh.timebox.ui.breeding.BreedingDetailScreen
import dev.zakyymuh.timebox.ui.breeding.BreedingDetailViewModel
import dev.zakyymuh.timebox.ui.breeding.BreedingListScreen
import dev.zakyymuh.timebox.ui.breeding.BreedingListViewModel
import dev.zakyymuh.timebox.ui.breeding.BreedingNewScreen
import dev.zakyymuh.timebox.ui.breeding.BreedingNewViewModel
import dev.zakyymuh.timebox.ui.soil.AirSpaceScreen
import dev.zakyymuh.timebox.ui.light.LightScreen
import dev.zakyymuh.timebox.ui.soil.AirSpaceViewModel
import dev.zakyymuh.timebox.ui.soil.SoilHistoryScreen
import dev.zakyymuh.timebox.ui.soil.SoilHistoryViewModel
import dev.zakyymuh.timebox.ui.soil.SoilStatusViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.zakyymuh.timebox.ui.dashboard.DashboardViewModel
import dev.zakyymuh.timebox.ui.history.HistoryScreen
import dev.zakyymuh.timebox.ui.history.HistoryViewModel
import dev.zakyymuh.timebox.ui.dictionary.DictionaryScreen
import dev.zakyymuh.timebox.ui.dictionary.DictionaryViewModel
import dev.zakyymuh.timebox.ui.dictionary.SpeciesScreen
import dev.zakyymuh.timebox.ui.dictionary.SpeciesViewModel
import dev.zakyymuh.timebox.ui.encyclopedia.EntryScreen
import dev.zakyymuh.timebox.ui.plants.CalendarScreen
import dev.zakyymuh.timebox.ui.plants.CalendarViewModel
import dev.zakyymuh.timebox.ui.plants.EditPlantScreen
import dev.zakyymuh.timebox.ui.plants.EditPlantViewModel
import dev.zakyymuh.timebox.ui.plants.PlantsScreen
import dev.zakyymuh.timebox.ui.plants.PlantsViewModel

/**
 * The app's screens. Always starts on the four pages (Register, Home, Collection, Sale),
 * on Home; when a notification or the widget asked for a particular screen ([start]), it
 * is opened on top once, so Back returns to Home rather than leaving the app.
 */
@Composable
fun AppNav(start: String?) {
    val context = LocalContext.current.applicationContext
    val nav = rememberNavController()
    // The four pages live at the bottom of the stack; screens on top can send you to one.
    val pages = rememberPages()
    val scope = rememberCoroutineScope()

    // A short horizontal slide, not the library's default 700ms crossfade. A back swipe
    // scrubs this animation with the finger: a crossfade shows two white screens through
    // each other, a slide moves the page away and reveals the one underneath.
    NavHost(
        navController = nav,
        startDestination = Destinations.DASHBOARD,
        enterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(SLIDE_MS))
        },
        exitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(SLIDE_MS)) { it / 4 }
        },
        popEnterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(SLIDE_MS)) { it / 4 }
        },
        popExitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(SLIDE_MS))
        },
    ) {
        composable(Destinations.DASHBOARD) { entry ->
            val vm: DashboardViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DashboardViewModel(
                            plants = ServiceLocator.plantRepository(context),
                            dex = ServiceLocator.dexRepository(context),
                            sales = ServiceLocator.saleRepository(context),
                            clock = ServiceLocator.clock,
                        )
                    }
                },
            )
            val soilVm: SoilStatusViewModel = viewModel(
                factory = viewModelFactory { initializer { SoilStatusViewModel(ServiceLocator.soilRepository(context)) } },
            )
            val soil by soilVm.status.collectAsStateWithLifecycle()
            val breedingVm: BreedingListViewModel = viewModel(
                factory = viewModelFactory { initializer { BreedingListViewModel(ServiceLocator.breedingRepository(context)) } },
            )
            val crosses by breedingVm.crosses.collectAsStateWithLifecycle()
            val collectionVm: CollectionViewModel = viewModel(
                factory = viewModelFactory { initializer { CollectionViewModel(ServiceLocator.dexRepository(context)) } },
            )
            val salesVm: SalesViewModel = viewModel(
                factory = viewModelFactory { initializer { SalesViewModel(ServiceLocator.saleRepository(context)) } },
            )
            // Each registration gets a fresh form: Save or ✕ moves on to the next round.
            var round by rememberSaveable { mutableIntStateOf(0) }
            HomePages(
                pages = pages,
                register = { active ->
                    key(round) {
                        val registerVm: DexEditViewModel = viewModel(
                            key = "register-$round",
                            factory = viewModelFactory {
                                initializer {
                                    DexEditViewModel(ServiceLocator.dexRepository(context), ServiceLocator.photoStore(context), 0L, true)
                                }
                            },
                        )
                        DexEditScreen(
                            viewModel = registerVm,
                            register = true,
                            active = active,
                            onDone = {
                                registerVm.discard()
                                round++
                                scope.launch { pages.show(Page.HOME) }
                            },
                            onSaved = { owned ->
                                round++
                                pages.collectionTab = if (owned) 0 else 1
                                scope.launch { pages.show(Page.COLLECTION) }
                            },
                            onDeleted = {},
                        )
                    }
                },
                home = {
                    DashboardScreen(
                        viewModel = vm,
                        soil = soil,
                        onOpenSoil = { entry.ifResumed { nav.go(Destinations.SOIL) } },
                        onOpenLight = { entry.ifResumed { nav.go(Destinations.LIGHT) } },
                        crosses = crosses,
                        onOpenBreeding = { entry.ifResumed { nav.go(Destinations.BREEDING) } },
                        onOpenPlants = { entry.ifResumed { nav.go(Destinations.PLANTS) } },
                        onOpenCollection = { scope.launch { pages.show(Page.COLLECTION) } },
                        onOpenHistory = { entry.ifResumed { nav.go(Destinations.HISTORY) } },
                        onOpenSales = { scope.launch { pages.show(Page.SALE) } },
                    )
                },
                collection = {
                    CollectionScreen(
                        viewModel = collectionVm,
                        onBack = null,
                        onOpen = { id -> entry.ifResumed { nav.go(Destinations.dex(id)) } },
                        onDictionary = { entry.ifResumed { nav.go(Destinations.ENCYCLOPEDIA) } },
                        onSelecting = { pages.selecting = it },
                        requestTab = pages.collectionTab,
                        onTabShown = { pages.collectionTab = null },
                    )
                },
                sale = {
                    SalesScreen(
                        viewModel = salesVm,
                        onBack = null,
                        onOpenPlant = { id -> entry.ifResumed { nav.go(Destinations.dex(id)) } },
                    )
                },
            )
        }

        composable(Destinations.BREEDING) { entry ->
            val vm: BreedingListViewModel = viewModel(
                factory = viewModelFactory { initializer { BreedingListViewModel(ServiceLocator.breedingRepository(context)) } },
            )
            BreedingListScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpen = { id -> entry.ifResumed { nav.go(Destinations.cross(id)) } },
                onAdd = { entry.ifResumed { nav.go(Destinations.BREEDING_NEW) } },
            )
        }

        composable(
            route = Destinations.BREEDING_NEW_ROUTE,
            arguments = listOf(navArgument("mother") { type = NavType.LongType; defaultValue = 0L }),
        ) { entry ->
            val mother = entry.arguments?.getLong("mother")?.takeIf { it != 0L }
            val vm: BreedingNewViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        BreedingNewViewModel(ServiceLocator.breedingRepository(context), ServiceLocator.dexRepository(context), mother)
                    }
                },
            )
            BreedingNewScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                // Show the new cross in this screen's place, so Back goes where Breed was tapped.
                onSaved = { id ->
                    entry.ifResumed {
                        nav.navigate(Destinations.cross(id)) { popUpTo(Destinations.BREEDING_NEW_ROUTE) { inclusive = true } }
                    }
                },
            )
        }

        composable(
            route = Destinations.CROSS,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val vm: BreedingDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        BreedingDetailViewModel(ServiceLocator.breedingRepository(context), ServiceLocator.dexRepository(context), id)
                    }
                },
            )
            BreedingDetailScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenPlant = { plant -> entry.ifResumed { nav.go(Destinations.dex(plant)) } },
            )
        }

        composable(Destinations.HISTORY) { entry ->
            val vm: HistoryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        HistoryViewModel(
                            plants = ServiceLocator.plantRepository(context),
                            dex = ServiceLocator.dexRepository(context),
                            notes = ServiceLocator.noteRepository(context),
                            clock = ServiceLocator.clock,
                        )
                    }
                },
            )
            HistoryScreen(viewModel = vm, onBack = { entry.ifResumed { nav.popBackStack() } })
        }

        composable(Destinations.PLANTS) { entry ->
            val vm: PlantsViewModel = viewModel(
                factory = viewModelFactory { initializer { PlantsViewModel(ServiceLocator.plantRepository(context)) } },
            )
            PlantsScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onCalendar = { entry.ifResumed { nav.go(Destinations.CALENDAR) } },
                onAdd = { entry.ifResumed { nav.go(Destinations.edit(0)) } },
                onEdit = { id -> entry.ifResumed { nav.go(Destinations.edit(id)) } },
                onEncyclopedia = { entry.ifResumed { nav.go(Destinations.ENCYCLOPEDIA) } },
            )
        }

        composable(Destinations.SOIL) { entry ->
            val vm: AirSpaceViewModel = viewModel(
                factory = viewModelFactory { initializer { AirSpaceViewModel(ServiceLocator.soilRepository(context)) } },
            )
            AirSpaceScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onHistory = { entry.ifResumed { nav.go(Destinations.SOIL_HISTORY) } },
            )
        }

        composable(Destinations.LIGHT) { entry ->
            val readings by remember { ServiceLocator.lightRepository(context).readingsFlow() }
                .collectAsStateWithLifecycle(initialValue = emptyList())
            LightScreen(
                readings = readings,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onSave = { ServiceLocator.lightRepository(context).save(it) },
                onClear = { ServiceLocator.lightRepository(context).clear() },
            )
        }

        composable(Destinations.SOIL_HISTORY) { entry ->
            val vm: SoilHistoryViewModel = viewModel(
                factory = viewModelFactory { initializer { SoilHistoryViewModel(ServiceLocator.soilRepository(context)) } },
            )
            SoilHistoryScreen(viewModel = vm, onBack = { entry.ifResumed { nav.popBackStack() } })
        }

        composable(
            route = Destinations.DEX,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val vm: DexDetailViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DexDetailViewModel(
                            ServiceLocator.dexRepository(context),
                            ServiceLocator.photoStore(context),
                            id,
                            ServiceLocator.saleRepository(context),
                        )
                    }
                },
            )
            DexDetailScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onEdit = { entry.ifResumed { nav.go(Destinations.dexEdit(id, owned = true)) } },
                onOpenEntry = { info -> entry.ifResumed { nav.go(Destinations.entry(info)) } },
                onOpenSpecies = { key -> entry.ifResumed { nav.go(Destinations.species(key)) } },
                // Plain navigate, not go: a child's page opens on top of its parent's.
                onOpenPlant = { plant -> entry.ifResumed { nav.navigate(Destinations.dex(plant)) } },
                onBreed = { entry.ifResumed { nav.go(Destinations.breedingNew(id)) } },
            )
        }

        composable(
            route = Destinations.DEX_EDIT,
            arguments = listOf(
                navArgument("id") { type = NavType.LongType },
                navArgument("owned") { type = NavType.BoolType },
            ),
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val owned = entry.arguments?.getBoolean("owned") ?: true
            val vm: DexEditViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DexEditViewModel(ServiceLocator.dexRepository(context), ServiceLocator.photoStore(context), id, owned)
                    }
                },
            )
            DexEditScreen(
                viewModel = vm,
                onDone = { entry.ifResumed { nav.popBackStack() } },
                // Straight to the list: the plant's page is gone, and popping to it first left
                // it blank (it could not close itself while still coming back into view).
                onDeleted = {
                    entry.ifResumed {
                        nav.popBackStack(Destinations.DASHBOARD, inclusive = false)
                        scope.launch { pages.show(Page.COLLECTION) }
                    }
                },
            )
        }

        // The dictionary took the encyclopedia's place: its route, and its write-ups as links.
        composable(Destinations.ENCYCLOPEDIA) { entry ->
            val vm: DictionaryViewModel = viewModel(
                factory = viewModelFactory { initializer { DictionaryViewModel(ServiceLocator.dexRepository(context)) } },
            )
            DictionaryScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                onOpenSpecies = { key -> entry.ifResumed { nav.go(Destinations.species(key)) } },
                onOpenEntry = { id -> entry.ifResumed { nav.go(Destinations.entry(id)) } },
            )
        }

        composable(
            route = Destinations.SPECIES,
            arguments = listOf(navArgument("key") { type = NavType.StringType }),
        ) { entry ->
            val key = entry.arguments?.getString("key").orEmpty()
            val vm: SpeciesViewModel = viewModel(
                factory = viewModelFactory { initializer { SpeciesViewModel(ServiceLocator.dexRepository(context), key) } },
            )
            SpeciesScreen(
                viewModel = vm,
                onBack = { entry.ifResumed { nav.popBackStack() } },
                // Plain navigate: a plant's page opens on top of the species.
                onOpenPlant = { id -> entry.ifResumed { nav.navigate(Destinations.dex(id)) } },
                onOpenEntry = { id -> entry.ifResumed { nav.go(Destinations.entry(id)) } },
            )
        }

        composable(
            route = Destinations.ENTRY,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            EntryScreen(
                id = entry.arguments?.getString("id").orEmpty(),
                onBack = { entry.ifResumed { nav.popBackStack() } },
            )
        }

        composable(Destinations.CALENDAR) { entry ->
            val vm: CalendarViewModel = viewModel(
                factory = viewModelFactory { initializer { CalendarViewModel(ServiceLocator.plantRepository(context)) } },
            )
            CalendarScreen(viewModel = vm, onBack = { entry.ifResumed { nav.popBackStack() } })
        }

        composable(
            route = Destinations.EDIT,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val vm: EditPlantViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { EditPlantViewModel(ServiceLocator.plantRepository(context), id) }
                },
            )
            EditPlantScreen(viewModel = vm, onDone = { entry.ifResumed { nav.popBackStack() } })
        }
    }

    var routed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!routed) {
            routed = true
            if (start != null) nav.go(start)
        }
    }
}

private const val SLIDE_MS = 280
