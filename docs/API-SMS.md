# API SMS (Navatel line) on the server

Since 4.14 the server sends, receives and stores the messages of the Navatel line. Phones never have the Navatel key.
They talk only to nsms-inbox, and only if their key is allowed.

```
phone (allowed key) ──▶ nsms-inbox ──▶ Navatel web service   (send)
                             ▲──────── cp.navatel.ir panel    (receive, fetched by the server)
```

## Setting it up

In the admin panel, «خط API نواتل»:

1. Enter the Navatel API key, sender number, template id and variable name. The template's whole text must be `#text#`.
   The key is stored on the server and never shown again. Leave the field empty to keep it.
2. Tick the phones that may use the line. The change works at once.

Receiving also needs `NAVATEL_USERNAME` and `NAVATEL_PASSWORD` in `/etc/nsms-inbox.env`. It starts once the sender number is set.

## Permissions

- The permission belongs to the **key**, and the server checks it on every call. The panel shows which phones were seen with each key.
  Phones appear there when they share their SIMs through the server.
- Phones that use the same key have the same permission. Make one key per phone in «کلیدها و دستگاه‌ها». The pairing QR shown
  by a phone («دستگاه‌ها») contains that phone's key, so a phone set up from it shares its key.
- An allowed phone can send, and sees **every** message of the line, including those sent by other phones and the panel.
- New keys start without permission. Keys that existed before 4.14, and the main key, keep it.
- Taking the permission away stops new messages. Messages already on that phone stay there.
- It covers only the API line. Any valid key can still use the SIMs of phones that share them.

## Behaviour

- **No double sending.** Every message has an id, and the server sends each id once. The app may safely repeat a request after losing the connection.
- **Unclear result.** If Navatel does not answer in 18 seconds the state is `unknown`: it may have been sent. It is not retried automatically.
- **Receiving.** The app keeps one request open on the server (`wait`), so a message reaches the phone as soon as the server has it.
  The server asks Navatel every 30 seconds while a phone is waiting, otherwise every 5 minutes, and at once when a phone or script asks and the last fetch is over 15 seconds old.
  After an error it waits at least a minute, so a wrong password does not lock the Navatel account.
- **Storage.** 30 days in `gateway.db` (`API_KEEP_DAYS`). «پاک کردن همه پیامک‌ها از سرور» also clears these.
- App versions before 4.14 still receive through `/inbox`, with the same permission, and send directly with the key stored on the phone.

## API

`Authorization: Bearer <key>`; 401 = unknown key, 403 = key without permission.

```bash
curl https://your-host/nsms/api/send     -H "Authorization: Bearer $KEY" -d '{"id":"my-id-0001","dest":"09121234567","text":"سلام"}'
curl https://your-host/nsms/api/messages -H "Authorization: Bearer $KEY" -d '{"after":0,"wait":20}'
```

`wait` (optional, up to 20 seconds) holds the call until something is new. Pass `last` from a reply as `after` in the next call. States: `received`, `sending`, `sent`, `failed`, `unknown`. Code: `server/nsms-inbox/nsms_api.py`.
