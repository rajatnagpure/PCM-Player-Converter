# Navigation Map

This document outlines the navigation flow of the PCM Player Converter application, built using Jetpack Compose Navigation.

## Where a file goes

A file can come from another app (**Share** or **Open with**) or from a tab's own file picker. In both cases the app first looks at it, and then the tab that can use it takes it.

```mermaid
graph TD
    X[Another app] --> MA[MainActivity] --> MV["MainViewModel.openFromOutside()"]
    MV -->|look at the file| I[(FileInbox)]
    I -->|raw samples, or no sound in it| C(Converter tab)
    I -->|WAV, MP3, M4A, video, …| G(Generator tab)
    CP[Converter's picker] --> C
    GP[Generator's picker] --> G
    C -->|"Turn it into PCM"| I
    G -->|raw samples| I
```

1. **Looking.** `LocalFileDataSource.look()` asks the sending app for the file's real name and reads the first 16 KB, without copying the file. The address itself says little: it often ends in a number.
2. **Deciding.** `FileSniffer.identify()` goes by the first bytes, then by the name. Raw PCM has no mark of its own, so it's what is left when nothing else fits. The result is a `FileKind`: raw, WAV, encoded, not sound, or empty.
3. **Delivering.** `FileInbox` holds the file until its tab is on screen and takes it. That way a file isn't lost while the app starts, and the same file can be opened twice.

What each tab does with a file:

| The file is | Converter | Generator |
|---|---|---|
| Raw samples | Selects it | Passes it on to the Converter |
| WAV | Selects it and fills in its settings. A compressed WAV is treated like an MP3. For a 24-bit or surround WAV it says that the app can't play that kind | Selects it |
| MP3, M4A, video, … | Says it would only play as noise, and offers **Turn it into PCM** (goes to the Generator) or **Use it anyway** | Selects it if this phone can decode it, and otherwise says so |
| A picture, an app, a document, … | Says there's no sound in it, and offers **Use it anyway** | Says there's no sound in it, and offers another try |

Switching tabs by hand doesn't take the file along.

**Which files other apps offer this one for** is set by the intent filters in `AndroidManifest.xml`:

- **Share:** sound, video, and `application/octet-stream`. Android has no type for `.pcm` or `.raw`, so it calls them octet-stream.
- **Open with:** every file, because of My Files, the file manager on Samsung phones. It gives a file it doesn't know, such as a `.pcm`, an *empty* type, and only `*/*` matches that. Version 8.2 listed the types here too. Then My Files said that no app can open a `.pcm`, and that's how most people open one. Samsung [knows about it and won't change it](https://github.com/keymanapp/keyman/issues/10133#issuecomment-2395742434). A filter for just the addresses that My Files uses isn't the answer: Android forgets the app someone chose with "Always" when the list of apps for a PDF differs from place to place.

The file pickers use the same types as Share, from `FileTypes.kt`. A download keeps the type that the web server gave it, so a real `.pcm` file can still have a wrong one and stay grey. That's why someone who closes the Converter's picker without a file is offered **Show every file**.

## Screen Flow

```mermaid
graph TD
    A[Launch App] -->|Initial State| B(Converter Screen)
    B --> C{Bottom Navigation}
    C -->|Select Generator| D(Generator Screen)
    C -->|Select Converter| B
    
    B --> E{Top App Bar}
    D --> E
    E -->|Click Help Icon| F(Need Help Screen)
    
    F -->|Back| B
    F -->|Back| D
```

## Global UI Components

- **AudioPlayerSheet**: Acts as a global modal overlay dialog that can be triggered from anywhere via the `MainViewModel`. When `isPlayerVisible` is true, the `AudioPlayerSheet` appears over the current screen.
- **PromoBanner**: A dismissable "Try Color Shift" card rendered above the `NavHost`, so it appears on both tabs (never on the Help screen). Visibility is decided by `PromoViewModel` / `PromoCapPolicy`, and re-evaluated on every `ON_RESUME`, for example after returning from the Play Store.

## Starting the app with a file

`AppNavigation` waits for the first back-stack entry (`currentBackStackEntryFlow.first()`) before it switches tabs, because a file can arrive before `NavHost` has set its graph.

## Screen analytics

`AppNavigation` registers a `NavController.OnDestinationChangedListener` that logs a `screen_view` for `converter`, `generator` and `help`; the player dialog and settings dialog log `player` / `settings` when opened.
