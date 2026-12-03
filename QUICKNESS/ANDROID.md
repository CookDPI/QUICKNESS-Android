# QUICKNESS for Android

This Android app wraps the existing QUICKNESS postcard protocol; `main.go` and `worker.js` are not rewritten or modified. Each local HTTP `CONNECT` request opens a secure WebSocket to the configured Cloudflare Worker. Client bytes are sent as text-frame JSON with the original `SNI`, `connect_port`, and standard-Base64 `packet` fields. Worker binary frames are written back to the local socket.

## Use

1. Enter the HTTPS URL for the deployed Worker (or its `wss://` URL).
2. Tap **Connect**. The app starts a foreground service listening only on `127.0.0.1:1080`.
3. Configure the client app to use `127.0.0.1:1080` as its HTTP proxy. HTTPS destinations are carried using `CONNECT`.
4. Tap **Disconnect** when finished. The notification also has a Stop action.

The listener supports HTTP `CONNECT`, matching the scope of the original Go client. It does not implement ordinary forward-proxy `GET`/`POST` requests, system-wide VPN routing, or HTTP/3/UDP.

## Build

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
