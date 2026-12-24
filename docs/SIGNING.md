# Making and keeping the signing key

Android only lets an update replace an app if both were signed with the same key. Lose the key and nobody can ever update File by File again: they would have to uninstall it, losing their decisions, and start afresh. So make it once and keep two copies.

**Never** put the key or its password in this repo, a chat, an email or a screenshot. This repo is public.

## 1. Make it (once, on your own computer)

You need Java installed. In a terminal, in a private folder that isn't a git repo:

```
keytool -genkeypair -v -keystore filebyfile-release.jks -alias filebyfile -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Kralnu Games"
```

It asks for a password. Use a long one from your password manager. The `-dname` part is visible to anyone who has the app, so it only says "Kralnu Games".

## 2. Back it up twice

1. Put `filebyfile-release.jks` in your password manager as an attachment, next to its password.
2. Copy the file to a USB stick kept somewhere else.

Check each copy opens: `keytool -list -keystore filebyfile-release.jks`

## 3. Give it to GitHub

In the repo: Settings > Secrets and variables > Actions > New repository secret. Add three:

| Name | Value |
| --- | --- |
| `FBF_KEYSTORE_BASE64` | what `base64 -w0 filebyfile-release.jks` prints (on a Mac: `base64 -i filebyfile-release.jks`) |
| `FBF_KEYSTORE_PASSWORD` | the password |
| `FBF_KEY_ALIAS` | `filebyfile` |

GitHub hides them and nobody can read them back, which is why the two backups matter.

## 4. Get a signed app

Actions > Build and test > Run workflow. The signed APK is in the run's "file-by-file" download. Nothing is published as a public Release; that waits until Kris says so.

## Test builds and the real one

Test builds are a separate app called `com.kralnugames.filebyfile.test`, signed with a throwaway key. They sit beside the real one and never block it. A test build made on a different machine may not install over an older one: uninstall the old test build first. Uninstalling never touches your files, only what the app remembers.
