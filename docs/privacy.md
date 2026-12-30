# Immich Wear privacy policy

Effective 30 December 2026.

Immich Wear is two apps, a watch app and a phone companion. This policy describes what they do
with your information.

## What the apps do with your information

You sign in on the phone companion with the address of your own Immich server, and either your email
and password or an API key from that server.

With email and password, the phone app signs in to your server and has it make an API key for the
watch, named "Immich Wear", with only the permissions that the watch app needs. Then it ends that
session. If the watch can't use the key, the phone app deletes it from your server. If the watch
doesn't answer or you close the app too early, the key can stay there until you delete it.
Your email and password are sent to your server and nowhere else. The phone app does not store your
password, and the watch never gets it.

The phone app sends the server address and the API key to the watch over Google Play services'
Wearable Data Layer. It clears them, your email and your password from the form once the watch has
signed in. To tell you whether your watch is ready, it also looks up the name of the connected watch
and whether Immich Wear is on it.

The watch app stores your server address, your account email as reported by your server, and your
API key. The API key is encrypted with a key held in the Android Keystore. The watch app then asks
your server for your photos, albums, favorites and memories, and shows them. When you favorite or
unfavorite a photo, it tells your server. When you search, the words go to your server. You enter them
with the voice input or keyboard of the watch, which have their own privacy policy.

If you choose the app's photo for your watch face, the watch app hands a photo and its date to that
watch face, which can be an app of another developer. Archived photos are left out.

To open faster and to work briefly without a connection, the watch app keeps a short list of recent
photo records and the thumbnails and photos you looked at in its cache. Signing out clears the
cache.

The watch and phone apps connect to one place only, the server address you entered. That server is
run by you or whoever hosts it for you. The developer of Immich Wear does not run it, cannot see
it and does not receive anything from it.

## What the apps do not do

- They do not send your data to the developer.
- They have no accounts and no servers of their own.
- They do not use analytics, advertising, crash reporting or any other telemetry.
- They do not share your data with anyone, apart from the photo that you put on a watch face.
- They do not work without an Immich server you provide.

## Network traffic

Requests go to the server address you entered. If you enter an address that starts with `http://`,
for example a server on your home network, the traffic is not encrypted and anyone on that network
can read it, including your password and API key. Use `https://` where
you can.

## Google Play services

The phone and watch apps use Google Play services' Wearable Data Layer to pass your sign-in
details from the phone to the watch, to find the watch, and to open the Play Store page of the other
app when you ask for it. Google handles that transport under its own terms and privacy
policy. No server run by the developer is involved.

## Data retention and deletion

The developer holds no data about you, so there is nothing to request or delete from the
developer.

Everything the watch app stores is on your watch:

- Sign out in the app to remove the cached photo records and images. Signing out also removes the
  saved server address and API key.
- Clear the app's storage in the watch settings, or uninstall the app, to remove everything it
  stored.
- Your Immich server and the photos on it are not touched by any of this. Manage them in Immich.
- You can revoke the API key in your Immich account settings at any time. Signing out on the watch
  does not remove it from the server.

## Permissions and why they are asked for

- Network access (watch and phone). Reaches your Immich server. Required.

## Children

The apps are not directed at children and collect nothing from anyone.

## Changes

If this policy changes, the date at the top changes with it. The current version stays at the same
public address.

## Contact

Open an issue at <https://github.com/nikosavola/immich-wear/issues>.

## Trademarks

Immich and the Immich logo are trademarks of their respective owners. Immich Wear is an unofficial
third-party app and is not affiliated with or endorsed by the Immich project.
