# Immich Wear privacy policy

Effective 30 December 2026.

Immich Wear is two apps, a watch app and a phone companion. This policy describes what they do
with your information.

## What the apps do with your information

You sign in with your own Immich server address and an API key from that server. You type them
into the phone companion, which sends them to the watch over Google Play services' Wearable Data
Layer. The phone app does not keep them after the transfer.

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
can read it, including your API key. Use `https://` where you can.

## Google Play services

The phone and watch apps use Google Play services' Wearable Data Layer to pass your sign-in
details from the phone to the watch. Google handles that transport under its own terms and privacy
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
- You can revoke the API key in your Immich account settings at any time.

## Permissions and why they are asked for

- Network access (watch). Reaches your Immich server. Required.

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
