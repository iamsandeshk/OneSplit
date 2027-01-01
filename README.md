# OneSplit

An offline Android app for tracking expenses and splitting bills, built with the One UI 9 (SESL9)
versions of AndroidX and Material Components. It runs on any phone or tablet with Android 8 or
later. It needs no root, no Samsung privileges and no internet permission.

![Home, Home scrolled, an expense, an account in dark and statistics in pure black](docs/screenshots/overview.png)

## What it does

- Groups with unlimited expenses, split equally, by amount, percentage, shares or item
- Discount, service charge, GST/tax and tip, shared in proportion to what each person had
- Money given to one person, who then owes all of it
- A pinned group, which expenses added from Home go to
- Several payers per expense, debt simplification, UPI payment links and QR codes
- Accounts for cash, banks, cards and wallets, whose balances follow what is paid from and into them
- Personal spending with a monthly budget, recurring expenses, payment reminders, statistics
- Receipt scanning on the device, with the recognised text editable before it is used
- PDF and CSV export, backup to and restore from a file, app lock with biometrics or screen lock
- Light, dark, pure black and follow-system themes, ten accents, plus wallpaper and custom colours

Amounts are whole paise or cents throughout, and every split adds up to the bill exactly.
Discount comes off first, service charge applies to what is left, tax applies to both, and tip is
on the discounted bill.

## Building

You need JDK 24 or later (SESL9 is Java 24 bytecode) and Android SDK platform 37.

### Getting the SESL9 libraries

They are published on GitHub Packages, which wants a login even for public packages. Either:

1. **Use a token.** Create a classic token with only the `read:packages` scope and put it in
   `~/.gradle/gradle.properties`, never in this repository:

   ```properties
   gpr.user=your-github-name
   gpr.key=your-token
   ```

   The environment variables `GPR_USER` and `GPR_KEY` work as well.

2. **Build them from source,** without a token: `scripts/build-sesl9.sh`. It checks out the exact
   upstream commits and publishes to `~/.m2/sesl9`, which the build looks in first.

Then:

```sh
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # add -Ponesplit.screenshots=<dir> to save every screen as PNG
./gradlew :app:lintDebug
```

The release build is minified but unsigned; add your own signing configuration to publish it.

### Dependencies

Versions are in `gradle/libs.versions.toml`. SESL modules keep the package names of the libraries
they replace, so `app/build.gradle.kts` excludes each stock counterpart everywhere. Leave those
exclusions in place when adding a library, or the build fails with duplicate classes.

## Code

| Package | Contents |
| --- | --- |
| `domain` | Money, splitting, balances, recurrence, UPI, receipt parsing |
| `data` | Room database, `Repository`, the in-memory `Ledger`, backup, preferences |
| `ui` | One activity, a fragment and view model per screen, themes |
| `work` | Recurring expenses, reminders, notifications |
| `util` | PDF and CSV export, text recognition |

`TabBar` is SESL9's floating bottom navigation plus the sliding pill behind the selected tab. The
four tabs stay alive side by side, which keeps their state and scroll position. Other pages
open over them on a phone and beside them from 840dp wide. Every tab has Settings at the top right.

`ScreenFragment` is the frame of every page: SESL9's expandable header with its floating toolbar.
When the page scrolls, the bar goes and the back button and actions stay behind on pills.
`HeaderBehavior` makes sure that any swipe down at the top opens the header again.

Third-party licences are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
