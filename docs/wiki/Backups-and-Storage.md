## See it in the app

Tap **⋮ > Settings > Storage and backups**, in Web Novels or Books. It shows when the last backup was made, or why it failed, where your files are, and how much room your chapters, books and backups take. It warns you when uninstalling the app would delete them.

| Storage and backups |
| :-: |
| <img src="https://raw.githubusercontent.com/wiki/arv-qa/LirivonReader/images/storage.png" width="250" alt="Drawn preview: Storage and backups"> |

## The Lirivon folder

Lirivon keeps its files in a **Lirivon** folder at the top of your phone's storage, which any file manager shows. Android calls the access this needs **access to all files**. The app uses it only for this folder.

| Folder | What is in it |
| --- | --- |
| Chapters | Downloaded novels and saved chapters |
| Backups | The automatic backups |
| Books | Books added by a link that you chose to keep on the phone |
| Cache | Other books added by a link. They are downloaded again when needed |
| Logs | A log of what the app did today, to find out why something went wrong. It is deleted the first time the app runs on a new day |

EPUBs made from Kindle, MOBI and FB2 files are not here but in the app's own cache. They are made again when needed.

- **If you uninstall the app,** the folder stays.
- **If you tapped Not now,** the files are in **Android > media > com.arvqa.novelreader > Lirivon** instead, and Android deletes them with the app. You can turn the access on later with **Allow access** in **⋮ > Settings > Storage and backups**. The app starts again and moves the files.
- **Don't rename or change files in Chapters,** or those chapters have to be downloaded again.
- Up to version 7.6.0 the folder was called NovelReader. The app renames it by itself and keeps everything in it.

## Automatic backups

Lirivon saves a backup when you leave the app, and keeps the last one from each of the last three days you used it. After you install the app again and allow access to the folder, it restores the newest one by itself. An update keeps everything as it is, so nothing is restored then.

The backups list the pages and books you read, so delete that folder if you give the phone to someone else.

## Cloud backup

Keep a copy in your own cloud, in case you lose the phone. In **⋮ > Settings > Storage and backups**, under **Cloud backup**, tap **New file** and choose a place, such as Google Drive. Lirivon then updates that file every few hours as you use the app, when you leave it, and your cloud's app uploads it. To update it at once, tap **Update now** there. It is off until you turn it on.

- **On a new phone,** tap **Existing file** and pick the file. Lirivon restores it first, then keeps it updated.
- **Use a different file for each phone.** It is a backup, not a way to keep two phones the same: two phones with one file would replace each other's backup.
- **Not every cloud works.** The place must let Lirivon keep updating a file. If it doesn't, the app says so and you can choose another.
- **If it fails,** the card says so. Tap **Try again**, or choose the file again.
- **Turn off** stops the updates and leaves the file where it is.
- The file isn't encrypted and lists what you read. Incognito mode is never in it.

## Back up and restore by hand

Tap **⋮ > Settings > Storage and backups**, then **Back up**, to save one file wherever you choose. On another phone, tap **Restore** there and pick it. Anything already on the phone keeps whichever copy is newer.

| In the backup | Not in the backup |
| --- | --- |
| Novels, their chapter lists and your place in each | Saved chapters |
| Whether each novel is finished and what it is about, as its site says | The covers of web novels |
| Reading progress, bookmarks, history and highlights | The book and comic files themselves |
| Statuses, categories and series | Website sign-ins |
| Your list of books, with places, bookmarks, highlights and notes | The [incognito library](https://github.com/arv-qa/LirivonReader/wiki/Incognito-Mode) |
| [Reading stats](https://github.com/arv-qa/LirivonReader/wiki/Reading-Stats) and goals | Fonts you added for books |
| Settings, themes and date formats among them, with the spots you showed Reader Mode on each site | |

After restoring on another phone, add the same book files again and each picks up where you left it. Books added by a link download again when you open them. To get the covers of your web novels back, tap **⋮ > Refresh all** on the shelf.

A backup made with a newer version may not restore in an older one.
