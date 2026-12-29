## See it in the app

Tap **⋮ > Storage and backups**, in Web Novels or Books. It shows when the last backup was made, or why it failed, where your files are, and how much room your chapters, books and backups take. It warns you when uninstalling the app would delete them.

## The Lirivon folder

Lirivon keeps its files in a **Lirivon** folder at the top of your phone's storage, which any file manager shows. Android calls the access this needs **access to all files**. The app uses it only for this folder.

| Folder | What is in it |
| --- | --- |
| Chapters | Downloaded novels and saved chapters |
| Backups | The automatic backups |
| Books | Books added by a link that you chose to keep on the phone |
| Cache | Other books added by a link, and EPUBs made from other files. They are made or downloaded again when needed |
| Logs | A log of what the app did today, to find out why something went wrong. It is deleted the first time the app runs on a new day |

- **If you uninstall the app,** the folder stays.
- **If you tapped Not now,** the files are in **Android > media > com.arvqa.novelreader > Lirivon** instead, and Android deletes them with the app. You can turn the access on later with **Allow access** in **⋮ > Storage and backups**. The app starts again and moves the files.
- **Don't rename or change files in Chapters,** or those chapters have to be downloaded again.
- Up to version 7.6.0 the folder was called NovelReader. The app renames it by itself and keeps everything in it.

## Automatic backups

Lirivon saves a backup when you leave the app, and keeps the last one from each of the last three days you used it. After you install the app again and allow access to the folder, it restores the newest one by itself. An update keeps everything as it is, so nothing is restored then.

The backups list the pages and books you read, so delete that folder if you give the phone to someone else.

## Back up and restore by hand

Tap **⋮ > Storage and backups**, then **Back up**, to save one file wherever you choose. On another phone, tap **Restore** there and pick it. Anything already on the phone keeps whichever copy is newer.

| In the backup | Not in the backup |
| --- | --- |
| Novels, their chapter lists and your place in each | Saved chapters |
| Reading progress, bookmarks, history and highlights | The book and comic files themselves |
| Statuses and categories | Website sign-ins |
| Your list of books, with places, bookmarks, highlights and notes | The [incognito library](https://github.com/arv-qa/LirivonReader/wiki/Incognito-Mode) |
| Settings, with the spots you showed Reader Mode on each site | |

After restoring on another phone, add the same book files again and each picks up where you left it. Books added by a link download again when you open them.

A backup made with a newer version may not restore in an older one.
