// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * کلاینت SIP کمینه روی UDP برای اتصال nsms به Asterisk (از راه تیل‌اسکیل): ثبت‌نام با Digest،
 * یک تماس هم‌زمان ورودی یا خروجی، لغو، رد و قطع. رسانه G.711 با RtpSession.
 * همه وضعیت فقط روی یک نخ (ex) عوض می‌شود؛ متدهای عمومی از هر نخی قابل صدا زدن‌اند.
 * این کلاس به اندروید وابسته نیست تا روی کامپیوتر هم آزموده شود.
 */
public final class SipClient {
    public interface Listener {
        /** connecting | registered | error | off */
        void onRegistration(String state, String info);
        /** dialing | ringing | active | ended ؛ info در ended دلیل پایان است */
        void onCall(String state, String number, boolean incoming, String info);
    }

    public interface AudioFactory { AudioIo create(); }

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int EXPIRES = 300;

    private final String host, user, pass;
    private final int port;
    private final AudioFactory audio;
    private final Listener listener;
    private final SecureRandom rnd = new SecureRandom();
    private final ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "sip"); t.setDaemon(true); return t; }
    });

    private final boolean tls;
    private DatagramSocket sock;       // UDP
    private volatile SSLSocket tsock;  // TLS
    private int localPort;
    private InetAddress server;
    private String localIp = "";
    private boolean stopping;
    private final String regCallId = rand(24), regTag = rand(10);
    private int regCseq = 1, regFails;
    private ScheduledFuture<?> regTimer;
    private String regState = "";
    private final Map<String, Req> reqs = new HashMap<>();
    private final Map<String, Call> calls = new HashMap<>();
    private volatile Call cur;
    /** شماره‌ای که تماس ورودی فعلی برای آن آمده (Request-URI)؛ پیش از onCall نوشته می‌شود */
    public volatile String dialed = "";
    /** سرور می‌گوید این تماس فقط برای همین کاربر زنگ می‌زند، پس پیام‌گیر خودش می‌تواند برش دارد */
    public volatile boolean direct;

    /** با tls، سیگنال با TLS (گواهی و نام سرور بررسی می‌شود) و صدا فقط با SRTP */
    public SipClient(String host, int port, boolean tls, String user, String pass, AudioFactory audio, Listener l) {
        this.host = host; this.tls = tls; this.port = port <= 0 ? (tls ? 5061 : 5060) : port;
        this.user = user; this.pass = pass; this.audio = audio; this.listener = l;
    }

    // ---------------------------------------------------------------- public

    public void start() {
        post(new Runnable() { @Override public void run() { register(); } });
        try {
            if (tls) ex.scheduleWithFixedDelay(guard(new Runnable() { @Override public void run() { if (tsock != null) transmit("\r\n\r\n"); } }), 25, 25, TimeUnit.SECONDS);
            ex.scheduleWithFixedDelay(guard(new Runnable() { @Override public void run() { checkNetwork(); } }), 10, 10, TimeUnit.SECONDS);
        } catch (RejectedExecutionException ignored) { }
    }

    /** تماس را قطع و ثبت‌نام را لغو می‌کند، بعد سوکت را می‌بندد */
    public void stop() {
        post(new Runnable() {
            @Override
            public void run() {
                if (stopping) return;
                stopping = true;
                if (cur != null) hangupNow();
                if (regTimer != null) regTimer.cancel(false);
                if ((sock == null && tsock == null) || !"registered".equals(regState)) { shutdown(); return; }
                send(registerReq(0));
                later(2500, new Runnable() { @Override public void run() { shutdown(); } });
            }
        });
    }

    /** شناسه SIP تماس جاری؛ سرور با آن همین تماس را پیدا می‌کند */
    public String callId() { Call c = cur; return c == null ? "" : c.id; }

    public void call(final String number) {
        post(new Runnable() { @Override public void run() { callNow(number); } });
    }

    public void answer() {
        post(new Runnable() { @Override public void run() { answerNow(); } });
    }

    /** قطع، لغو یا رد؛ بسته به حالت تماس */
    public void hangup() { hangup(486); }

    /** code فقط برای رد تماس ورودیِ پاسخ‌داده‌نشده است */
    public void hangup(final int code) {
        post(new Runnable() { @Override public void run() { if (cur != null) { rejectCode = code; hangupNow(); rejectCode = 486; } } });
    }
    private int rejectCode = 486;

    public void key(final char k) {
        post(new Runnable() { @Override public void run() { if (cur != null && cur.rtp != null) cur.rtp.key(k); } });
    }

    /** تماس جاری به داخلی دیگری داده شود (REFER)؛ نتیجه با onCall و info «transfer:کد» می‌آید، و سرور خودش تماس ما را تمام می‌کند */
    public void transfer(final String ext) {
        post(new Runnable() {
            @Override
            public void run() {
                if (cur == null || !"active".equals(cur.state) || !ext.matches("[0-9]{2,5}")) return;
                Req r = dialogReq(cur, "REFER");
                r.extra = contact() + "Refer-To: <sip:" + ext + "@" + host + ">\r\nReferred-By: <sip:" + user + "@" + host + ">\r\n";
                listener.onCall("active", cur.number, cur.incoming, "transfer:");
                send(r);
            }
        });
    }

    private void onReferFinal(final Call c, int code) {
        if (c != cur) return;
        if (code >= 300) { listener.onCall("active", c.number, c.incoming, "transfer:" + code); return; }
        later(4000, new Runnable() { @Override public void run() { if (c == cur) hangupNow(); } });      // اگر سرور BYE نفرستاد
    }

    public void setMuted(final boolean m) {
        post(new Runnable() {
            @Override
            public void run() { if (cur != null) { cur.muted = m; if (cur.rtp != null) cur.rtp.setMuted(m); } }
        });
    }

    // ---------------------------------------------------------------- thread + network

    private Runnable guard(final Runnable r) {
        return new Runnable() {
            @Override
            public void run() { try { r.run(); } catch (Throwable t) { /* یک پیام خراب نباید نخ را بکشد */ } }
        };
    }

    private void post(Runnable r) {
        try { ex.execute(guard(r)); } catch (RejectedExecutionException ignored) { }
    }

    private ScheduledFuture<?> later(long ms, Runnable r) {
        try { return ex.schedule(guard(r), ms, TimeUnit.MILLISECONDS); } catch (RejectedExecutionException e) { return null; }
    }

    private void shutdown() {
        if (sock != null) sock.close();
        closeTls();
        setReg("off", "");
        ex.shutdownNow();
    }

    private String routeIp() throws Exception {
        InetAddress a = null;
        for (InetAddress x : InetAddress.getAllByName(host)) if (x instanceof Inet4Address) { a = x; break; }
        if (a == null) throw new java.net.UnknownHostException(host);
        server = a;
        DatagramSocket probe = new DatagramSocket();
        try {
            probe.connect(a, port);
            return probe.getLocalAddress().getHostAddress();
        } finally { probe.close(); }
    }

    private void bind() throws Exception {
        String ip = routeIp();
        if (tls) { if (tsock == null || !ip.equals(localIp)) connectTls(ip); return; }
        if (sock != null && !sock.isClosed() && ip.equals(localIp)) return;
        if (sock != null) sock.close();
        localIp = ip;
        final DatagramSocket s = new DatagramSocket();
        sock = s;
        localPort = s.getLocalPort();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[65535];
                while (!s.isClosed()) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { s.receive(p); } catch (Exception e) {
                        if (s.isClosed()) return;
                        try { Thread.sleep(200); } catch (InterruptedException i) { return; }
                        continue;
                    }
                    final InetAddress from = p.getAddress();
                    final String msg = new String(buf, 0, p.getLength(), UTF8);
                    post(new Runnable() {
                        @Override
                        public void run() { if (from.equals(server)) handle(new Msg(msg)); }
                    });
                }
            }
        }, "sip-rx");
        t.setDaemon(true);
        t.start();
    }

    private void closeTls() {
        SSLSocket s = tsock; tsock = null;
        if (s != null) try { s.close(); } catch (Exception ignored) { }
    }

    private void connectTls(String ip) throws Exception {
        closeTls();
        Socket raw = new Socket();
        final SSLSocket s;
        try {
            raw.connect(new InetSocketAddress(server, port), 8000);
            raw.setTcpNoDelay(true);
            raw.setSoTimeout(8000);
            s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, port, true);
            boolean checked = false;
            try {
                SSLParameters p = s.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");      // نام روی گواهی باید همین سرور باشد
                s.setSSLParameters(p);
                checked = true;
            } catch (NoSuchMethodError e) { /* اندروید پیش از ۷ */ }
            s.startHandshake();
            if (!checked && !HttpsURLConnection.getDefaultHostnameVerifier().verify(host, s.getSession())) throw new SSLException("host name");
            s.setSoTimeout(100000);     // سرور هر ۳۰ ثانیه OPTIONS می‌فرستد؛ سکوت طولانی یعنی اتصال مرده
        } catch (Exception e) { raw.close(); throw e; }
        localIp = ip;
        localPort = s.getLocalPort();
        tsock = s;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try { readTls(s); } catch (Exception ignored) { }
                try { s.close(); } catch (Exception ignored) { }
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (tsock != s) return;
                        tsock = null;
                        if (stopping) { shutdown(); return; }
                        setReg("connecting", "");
                        if (regTimer != null) regTimer.cancel(false);
                        registerIn(2);
                    }
                });
            }
        }, "sip-rx");
        t.setDaemon(true);
        t.start();
    }

    /** جدا کردن پیام‌ها از جریان TCP بر اساس Content-Length */
    private void readTls(final SSLSocket s) throws Exception {
        InputStream in = new BufferedInputStream(s.getInputStream());
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int nl = 0;
        for (int c; (c = in.read()) >= 0; ) {
            if (head.size() == 0 && (c == '\r' || c == '\n')) continue;     // keep-alive
            head.write(c);
            if (head.size() > 65535) return;
            if (c == '\n') nl++; else if (c != '\r') nl = 0;
            if (nl < 2) continue;
            nl = 0;
            Matcher m = Pattern.compile("(?im)^(?:content-length|l)[ \t]*:[ \t]*(\\d{1,6})").matcher(new String(head.toByteArray(), UTF8));
            byte[] body = new byte[m.find() ? Math.min(Integer.parseInt(m.group(1)), 65535) : 0];
            for (int got = 0, n; got < body.length; got += n) if ((n = in.read(body, got, body.length - got)) < 0) return;
            head.write(body, 0, body.length);
            final String msg = new String(head.toByteArray(), UTF8);
            head.reset();
            post(new Runnable() { @Override public void run() { if (tsock == s) handle(new Msg(msg)); } });
        }
    }

    /** اگر نشانی گوشی عوض شد (وای‌فای/داده/تیل‌اسکیل) دوباره ثبت‌نام کن */
    private void checkNetwork() {
        if (stopping || cur != null || "auth".equals(regError)) return;
        String ip;
        try { ip = routeIp(); } catch (Exception e) { return; }
        if (!ip.equals(localIp)) register();
    }

    private void transmit(String m) {
        try {
            byte[] b = m.getBytes(UTF8);
            if (tls) { SSLSocket s = tsock; if (s != null) { s.getOutputStream().write(b); s.getOutputStream().flush(); } return; }
            sock.send(new DatagramPacket(b, b.length, server, port));
        } catch (Exception ignored) { /* ارسال دوباره یا پایان مهلت رسیدگی می‌کند */ }
    }

    // ---------------------------------------------------------------- client transactions

    private final class Req {
        String method, uri, from, to, callId, extra = "", body = "", auth = "", branch = newBranch(), wire;
        int cseq, authTries;
        long delay = 500, deadline;
        boolean provisional;
        Call call;
        ScheduledFuture<?> timer;
        String key() { return branch + " " + method; }
    }

    private void send(Req r) {
        r.wire = r.method + " " + r.uri + " SIP/2.0\r\n"
                + "Via: SIP/2.0/" + (tls ? "TLS " : "UDP ") + localIp + ":" + localPort + ";rport;branch=" + r.branch + "\r\n"
                + "Max-Forwards: 70\r\nFrom: " + r.from + "\r\nTo: " + r.to + "\r\nCall-ID: " + r.callId + "\r\n"
                + "CSeq: " + r.cseq + " " + r.method + "\r\n" + r.extra + r.auth + "User-Agent: nsms\r\n"
                + "Content-Length: " + r.body.getBytes(UTF8).length + "\r\n\r\n" + r.body;
        transmit(r.wire);
        if ("ACK".equals(r.method)) return;
        r.delay = 500;
        r.provisional = false;
        r.deadline = System.nanoTime() + ("REGISTER".equals(r.method) ? 12 : 32) * 1000000000L;
        reqs.put(r.key(), r);
        retry(r);
    }

    private void retry(final Req r) {
        r.timer = later(r.delay, new Runnable() {
            @Override
            public void run() {
                if (reqs.get(r.key()) != r || r.provisional) return;
                if (System.nanoTime() > r.deadline) { reqs.remove(r.key()); onTimeout(r); return; }
                if (!tls) transmit(r.wire);     // TCP خودش دوباره می‌فرستد
                r.delay = Math.min(r.delay * 2, 4000);
                retry(r);
            }
        });
    }

    private void onTimeout(Req r) {
        if ("REGISTER".equals(r.method)) regFailed("timeout");
        else if ("INVITE".equals(r.method)) finish(r.call, "timeout");
        else if ("REFER".equals(r.method)) onReferFinal(r.call, 408);
    }

    private void onResponse(Msg m) {
        Matcher b = Pattern.compile("branch=([^;,\\s]+)").matcher(m.get("via"));
        String[] cs = m.get("cseq").split("\\s+");
        if (!b.find() || cs.length < 2) return;
        String method = cs[1];
        Req r = reqs.get(b.group(1) + " " + method);
        if ("INVITE".equals(method) && m.code >= 200) {
            Call c = calls.get(m.get("call-id"));
            if (m.code >= 300) ackFailure(m, b.group(1), cs[0], c);
            else if (r == null && c != null && c.ackWire != null) transmit(c.ackWire); // 200 تکراری
        }
        if (r == null) return;
        if (m.code < 200) {
            if (!"INVITE".equals(method)) return;
            r.provisional = true;
            onProvisional(r, m);
            return;
        }
        reqs.remove(r.key());
        if (r.timer != null) r.timer.cancel(false);
        if ((m.code == 401 || m.code == 407) && r.authTries < 2 && !(r.call != null && r.call.cancelled && "INVITE".equals(method))) {
            String a = r.authTries == 0 || m.challenge().toLowerCase(Locale.ROOT).contains("stale=true") ? authFor(r, m) : null;
            if (a != null) {
                r.authTries++;
                r.auth = a;
                r.branch = newBranch();
                r.cseq = r.call != null ? ++r.call.cseq : regCseq++;
                send(r);
                return;
            }
        }
        if ("REGISTER".equals(method)) onRegisterFinal(r, m);
        else if ("INVITE".equals(method)) onInviteFinal(r, m);
        else if ("REFER".equals(method)) onReferFinal(r.call, m.code);
    }

    // ---------------------------------------------------------------- REGISTER

    private String regError = "";

    private void setReg(String s, String info) {
        regState = s;
        regError = "error".equals(s) ? info : "";
        listener.onRegistration(s, info);
    }

    private Req registerReq(int expires) {
        Req r = new Req();
        r.method = "REGISTER";
        r.uri = "sip:" + host;
        r.to = "<sip:" + user + "@" + host + ">";
        r.from = r.to + ";tag=" + regTag;
        r.callId = regCallId;
        r.cseq = regCseq++;
        r.extra = contact() + "Expires: " + expires + "\r\n";
        return r;
    }

    private void register() {
        if (stopping) return;
        if (regTimer != null) regTimer.cancel(false);
        for (Req q : new ArrayList<>(reqs.values())) if ("REGISTER".equals(q.method)) reqs.remove(q.key());
        if (!"registered".equals(regState)) setReg("connecting", "");
        try { bind(); }
        catch (SSLException e) { regFailed("cert"); return; }
        catch (Exception e) { regFailed("network"); return; }
        send(registerReq(EXPIRES));
    }

    private void registerIn(long sec) {
        regTimer = later(sec * 1000, new Runnable() { @Override public void run() { register(); } });
    }

    private void regFailed(String why) {
        if (stopping) { shutdown(); return; }
        setReg("error", why);
        // رمز اشتباه را تکرار نکن؛ fail2ban سرور نشانی گوشی را می‌بندد
        if (!"auth".equals(why)) registerIn(Math.min(60, 5L << Math.min(regFails++, 4)));
    }

    private void onRegisterFinal(Req r, Msg m) {
        if (stopping) { if (r.extra.contains("Expires: 0\r\n")) shutdown(); return; }
        if (m.code >= 200 && m.code < 300) {
            regFails = 0;
            int exp = EXPIRES;
            Matcher e = Pattern.compile("expires=(\\d+)").matcher(m.get("contact"));
            if (e.find()) exp = Integer.parseInt(e.group(1));
            else if (m.get("expires").matches("\\d{1,6}")) exp = Integer.parseInt(m.get("expires"));
            setReg("registered", "");
            registerIn(Math.max(20, exp / 2));
        } else regFailed(m.code == 401 || m.code == 403 || m.code == 407 ? "auth" : String.valueOf(m.code));
    }

    // ---------------------------------------------------------------- calls

    private static final class Call {
        String id, number, local, remote, target, state = "dialing", ackWire, lastResponse;
        boolean incoming, cancelled, muted, acked;
        int cseq = 1, port, payload = -1, events = -1;
        InetAddress ip;
        Req invite;
        Msg offer;
        DatagramSocket rtpSock;
        RtpSession rtp;
        String profile = "RTP/AVP", cryptoTag = "1";
        byte[] myKey, peerKey;
        Srtp in, out;
    }

    private void callNow(String number) {
        if (cur != null) return;
        if (!"registered".equals(regState) || stopping) { listener.onCall("ended", number, false, "offline"); return; }
        if (!number.matches("[A-Za-z0-9*#+._-]{1,64}")) { listener.onCall("ended", number, false, "404"); return; }
        Call c = new Call();
        c.id = rand(24);
        c.number = number;
        String uri = "sip:" + number.replace("#", "%23") + "@" + host;
        c.target = uri;
        c.local = "<sip:" + user + "@" + host + ">;tag=" + rand(10);
        c.remote = "<" + uri + ">";
        try { c.rtpSock = new DatagramSocket(); } catch (Exception e) { listener.onCall("ended", number, false, "network"); return; }
        cur = c;
        calls.put(c.id, c);
        Req r = dialogReq(c, "INVITE");
        r.extra = contact() + ALLOW + "Content-Type: application/sdp\r\n";
        r.body = sdp(c, "0 8 101");
        c.invite = r;
        listener.onCall("dialing", number, false, "");
        send(r);
    }

    private Req dialogReq(Call c, String method) {
        Req r = new Req();
        r.method = method; r.uri = c.target; r.from = c.local; r.to = c.remote; r.callId = c.id; r.call = c;
        r.cseq = "ACK".equals(method) ? c.cseq : ++c.cseq;
        return r;
    }

    private void onProvisional(Req r, Msg m) {
        Call c = r.call;
        if (c.cancelled) { sendCancel(c); return; }
        if (m.code >= 180 && c == cur && "dialing".equals(c.state)) {
            c.state = "ringing";
            listener.onCall("ringing", c.number, false, "");
        }
    }

    private void onInviteFinal(Req r, Msg m) {
        Call c = r.call;
        if (m.code >= 300) { finish(c, String.valueOf(m.code)); return; }
        c.remote = m.get("to");
        c.target = uriOf(m.get("contact"), c.target);
        c.cseq = r.cseq;
        Req ack = dialogReq(c, "ACK");
        ack.auth = r.auth;
        send(ack);
        c.ackWire = ack.wire;
        if (c.cancelled) { send(dialogReq(c, "BYE")); return; }  // پاسخ هم‌زمان با لغو رسید
        if (!parseSdp(c, m.body)) { send(dialogReq(c, "BYE")); finish(c, "488"); return; }
        activate(c);
    }

    private void ackFailure(Msg m, String branch, String cseq, Call c) {
        String uri = c != null ? c.target : uriOf(m.get("to"), "sip:" + host);
        transmit("ACK " + uri + " SIP/2.0\r\nVia: SIP/2.0/" + (tls ? "TLS " : "UDP ") + localIp + ":" + localPort + ";rport;branch=" + branch
                + "\r\nMax-Forwards: 70\r\nFrom: " + m.get("from") + "\r\nTo: " + m.get("to") + "\r\nCall-ID: " + m.get("call-id")
                + "\r\nCSeq: " + cseq + " ACK\r\nContent-Length: 0\r\n\r\n");
    }

    private void sendCancel(Call c) {
        Req i = c.invite;
        if (reqs.get(i.key()) != i || reqs.containsKey(i.branch + " CANCEL")) return;
        Req r = new Req();
        r.method = "CANCEL"; r.uri = i.uri; r.from = i.from; r.to = i.to; r.callId = i.callId;
        r.cseq = i.cseq; r.branch = i.branch; r.call = c;
        send(r);
    }

    private void activate(Call c) {
        c.state = "active";
        c.rtp = new RtpSession(c.rtpSock, audio.create());
        c.rtp.setRemote(c.ip, c.port, c.payload);
        c.rtp.setEvents(c.events);
        c.rtp.setCrypto(c.in, c.out);
        c.rtp.setMuted(c.muted);
        c.rtp.start();
        listener.onCall("active", c.number, c.incoming, "");
    }

    private void answerNow() {
        final Call c = cur;
        if (c == null || !c.incoming || !"ringing".equals(c.state)) return;
        c.lastResponse = response(c.offer, 200, "OK", c.local, contact() + ALLOW + "Content-Type: application/sdp\r\n", sdp(c, c.payload + (c.events < 0 ? "" : " " + c.events)));
        transmit(c.lastResponse);
        activate(c);
        repeatFinal(c, true, 500, 0);
    }

    /** پاسخ نهایی INVITE (قبول، رد یا لغو) تا رسیدن ACK تکرار می‌شود (UDP) */
    private void repeatFinal(final Call c, final boolean ok, final long delay, final long total) {
        later(delay, new Runnable() {
            @Override
            public void run() {
                if (c.acked || (ok && c != cur)) return;
                if (total > 32000) { if (!ok) return; send(dialogReq(c, "BYE")); finish(c, "timeout"); return; }
                transmit(c.lastResponse);
                repeatFinal(c, ok, Math.min(delay * 2, 4000), total + delay);
            }
        });
    }

    private void hangupNow() {
        Call c = cur;
        if ("active".equals(c.state)) send(dialogReq(c, "BYE"));
        else if (c.incoming) {
            c.lastResponse = response(c.offer, rejectCode, rejectCode == 486 ? "Busy Here" : rejectCode == 480 ? "Temporarily Unavailable" : "Service Unavailable", c.local, "", "");
            transmit(c.lastResponse);
            repeatFinal(c, false, 500, 0);
        } else {
            c.cancelled = true;
            if (c.invite.provisional) sendCancel(c);   // وگرنه بعد از اولین پاسخ موقت
        }
        finish(c, "local");
    }

    private void finish(final Call c, String why) {
        if (c.rtp != null) c.rtp.stop();
        else if (c.rtpSock != null) c.rtpSock.close();
        c.rtp = null;
        // پیام‌های دیررس همین تماس هنوز باید پاسخ بگیرند
        later(40000, new Runnable() { @Override public void run() { calls.remove(c.id); } });
        if (c != cur) return;
        cur = null;
        c.state = "ended";
        listener.onCall("ended", c.number, c.incoming, why);
    }

    // ---------------------------------------------------------------- incoming requests

    private void handle(Msg m) {
        if (m.code > 0) { onResponse(m); return; }
        Call c = calls.get(m.get("call-id"));
        switch (m.method) {
            case "INVITE": onInvite(m, c); break;
            case "ACK": if (c != null) c.acked = true; break;
            case "BYE":
                transmit(response(m, c == null ? 481 : 200, c == null ? "Call Does Not Exist" : "OK", null, "", ""));
                if (c != null && c == cur) finish(c, "remote");
                break;
            case "CANCEL":
                transmit(response(m, c == null ? 481 : 200, c == null ? "Call Does Not Exist" : "OK", c == null ? null : c.local, "", ""));
                if (c != null && c == cur && c.incoming && "ringing".equals(c.state)) {
                    c.lastResponse = response(c.offer, 487, "Request Terminated", c.local, "", "");
                    transmit(c.lastResponse);
                    repeatFinal(c, false, 500, 0);
                    finish(c, "missed");
                }
                break;
            case "NOTIFY":      // پیشرفت انتقال
                transmit(response(m, c == null ? 481 : 200, c == null ? "Call Does Not Exist" : "OK", null, "", ""));
                break;
            case "OPTIONS": transmit(response(m, 200, "OK", null, ALLOW, "")); break;
            default: transmit(response(m, 405, "Method Not Allowed", null, ALLOW, ""));
        }
    }

    private void onInvite(Msg m, Call c) {
        if (c != null) {
            if (c.offer != null && c.offer.get("cseq").equals(m.get("cseq"))) { transmit(c.lastResponse); return; } // تکراری
            if (c != cur || !"active".equals(c.state)) { transmit(response(m, 481, "Call Does Not Exist", null, "", "")); return; }
            if (!m.body.isEmpty() && !parseSdp(c, m.body)) { transmit(response(m, 488, "Not Acceptable Here", null, "", "")); return; }
            c.rtp.setRemote(c.ip, c.port, c.payload);
            c.rtp.setEvents(c.events);
            c.rtp.setCrypto(c.in, c.out);
            c.offer = m;
            c.lastResponse = response(m, 200, "OK", null, contact() + "Content-Type: application/sdp\r\n", sdp(c, c.payload + (c.events < 0 ? "" : " " + c.events)));
            transmit(c.lastResponse);
            return;
        }
        String to = m.get("to") + ";tag=" + rand(10);
        if (cur != null || stopping) { transmit(response(m, 486, "Busy Here", to, "", "")); return; }
        c = new Call();
        if (!parseSdp(c, m.body)) { transmit(response(m, 488, "Not Acceptable Here", to, "", "")); return; }
        try { c.rtpSock = new DatagramSocket(); } catch (Exception e) { transmit(response(m, 500, "Server Error", to, "", "")); return; }
        c.incoming = true;
        c.state = "ringing";
        c.id = m.get("call-id");
        c.offer = m;
        c.local = to;
        c.remote = m.get("from");
        c.target = uriOf(m.get("contact"), uriOf(c.remote, "sip:" + host));
        Matcher n = Pattern.compile("sips?:([^@>;]+)@").matcher(c.remote);
        c.number = n.find() ? n.group(1).replace("%23", "#").replace("%2B", "+") : "";
        Matcher d = Pattern.compile("^sips?:([^@>;]+)@").matcher(m.uri);
        direct = "1".equals(m.get("x-nsms-direct"));
        dialed = d.find() ? d.group(1).replace("%2B", "+").replace("%2b", "+") : "";
        cur = c;
        calls.put(c.id, c);
        c.lastResponse = response(m, 180, "Ringing", c.local, contact(), "");
        transmit(c.lastResponse);
        listener.onCall("ringing", c.number, true, "");
    }

    private String response(Msg m, int code, String reason, String to, String extra, String body) {
        StringBuilder b = new StringBuilder("SIP/2.0 " + code + " " + reason + "\r\n");
        for (String v : m.all("via")) b.append("Via: ").append(v).append("\r\n");
        for (String v : m.all("record-route")) b.append("Record-Route: ").append(v).append("\r\n");
        if (to == null) to = m.get("to").contains("tag=") ? m.get("to") : m.get("to") + ";tag=" + rand(10);
        return b.append("From: ").append(m.get("from")).append("\r\nTo: ").append(to)
                .append("\r\nCall-ID: ").append(m.get("call-id")).append("\r\nCSeq: ").append(m.get("cseq")).append("\r\n")
                .append(extra).append("User-Agent: nsms\r\nContent-Length: ").append(body.getBytes(UTF8).length)
                .append("\r\n\r\n").append(body).toString();
    }

    // ---------------------------------------------------------------- SDP

    private String sdp(Call c, String formats) {
        if (tls && c.peerKey == null) c.profile = "RTP/SAVP";       // پیشنهاد ما
        if (tls) newKey(c);
        long id = System.currentTimeMillis() / 1000;
        StringBuilder b = new StringBuilder("v=0\r\no=- " + id + " " + id + " IN IP4 " + localIp + "\r\ns=nsms\r\nc=IN IP4 " + localIp
                + "\r\nt=0 0\r\nm=audio " + c.rtpSock.getLocalPort() + " " + c.profile + " " + formats + "\r\n");
        if (tls) b.append("a=crypto:").append(c.cryptoTag).append(" " + Srtp.SUITE + " inline:").append(b64(c.myKey)).append("\r\n");
        for (String f : formats.split(" ")) b.append("0".equals(f) ? "a=rtpmap:0 PCMU/8000\r\n" : "8".equals(f) ? "a=rtpmap:8 PCMA/8000\r\n"
                : "a=rtpmap:" + f + " telephone-event/8000\r\na=fmtp:" + f + " 0-16\r\n");
        return b.append("a=ptime:20\r\na=sendrecv\r\n").toString();
    }

    private void newKey(Call c) {
        if (c.myKey != null) return;
        c.myKey = new byte[Srtp.KEY];
        rnd.nextBytes(c.myKey);
        try { c.out = new Srtp(c.myKey); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** کلید طرف مقابل؛ با TLS نبودن آن یعنی تماس برقرار نشود، نه اینکه بی‌رمز شود */
    private boolean parseCrypto(Call c, String s) {
        Matcher k = Pattern.compile("(?m)^a=crypto:(\\d{1,9}) " + Srtp.SUITE + " inline:([A-Za-z0-9+/]{40})(\\S*)").matcher(s);
        while (k.find()) {
            if (k.group(3).contains(":")) continue;                 // MKI پشتیبانی نمی‌شود
            byte[] key = unb64(k.group(2));
            c.cryptoTag = k.group(1);
            if (Arrays.equals(key, c.peerKey)) return true;         // re-INVITE با همان کلید: شمارنده‌ها بمانند
            try { c.in = new Srtp(key); } catch (Exception e) { return false; }
            c.peerKey = key;
            return true;
        }
        return false;
    }

    private static final String B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    // java.util.Base64 در اندروید پیش از ۸ نیست و این کلاس به اندروید وابسته نیست؛ طول‌ها همیشه مضرب ۳ و ۴ اند
    private static String b64(byte[] d) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length; i += 3) {
            int v = (d[i] & 0xFF) << 16 | (d[i + 1] & 0xFF) << 8 | (d[i + 2] & 0xFF);
            for (int k = 18; k >= 0; k -= 6) b.append(B64.charAt(v >> k & 63));
        }
        return b.toString();
    }

    private static byte[] unb64(String s) {
        byte[] d = new byte[s.length() / 4 * 3];
        for (int i = 0, o = 0; i < s.length(); i += 4) {
            int v = 0;
            for (int k = 0; k < 4; k++) v = v << 6 | B64.indexOf(s.charAt(i + k));
            d[o++] = (byte) (v >> 16); d[o++] = (byte) (v >> 8); d[o++] = (byte) v;
        }
        return d;
    }

    private boolean parseSdp(Call c, String s) {
        Matcher m = Pattern.compile("(?m)^m=audio (\\d+) (RTP/S?AVP) ([\\d ]+)").matcher(s);
        if (!m.find()) return false;
        if (tls ? !parseCrypto(c, s) : !"RTP/AVP".equals(m.group(2))) return false;
        c.profile = m.group(2);
        // نشانی بخش صدا بر نشانی کل نشست مقدم است
        Matcher ip = Pattern.compile("(?m)^c=IN IP4 ([0-9.]+)").matcher(s);
        if (!ip.find(m.end()) && !ip.find(0)) return false;
        String list = " " + m.group(3).trim().replaceAll(" +", " ") + " ";
        Matcher t = Pattern.compile("(?mi)^a=rtpmap:(\\d{2,3}) telephone-event/8000").matcher(s);
        c.events = t.find() && list.contains(" " + t.group(1) + " ") && Integer.parseInt(t.group(1)) < 128 ? Integer.parseInt(t.group(1)) : -1;
        for (String f : m.group(3).trim().split(" +")) {
            if (!"0".equals(f) && !"8".equals(f)) continue;
            try { c.ip = InetAddress.getByName(ip.group(1)); } catch (Exception e) { return false; }
            c.port = Integer.parseInt(m.group(1));
            c.payload = Integer.parseInt(f);
            return c.port > 0 && c.port < 65536;
        }
        return false;
    }

    // ---------------------------------------------------------------- helpers

    private static final String ALLOW = "Allow: INVITE, ACK, CANCEL, BYE, OPTIONS\r\n";

    private String contact() { return "Contact: <sip:" + user + "@" + localIp + ":" + localPort + (tls ? ";transport=tls" : "") + ">\r\n"; }

    private String authFor(Req r, Msg m) {
        String hdr = m.challenge();
        String realm = attr(hdr, "realm"), nonce = attr(hdr, "nonce"), qop = attr(hdr, "qop"), opaque = attr(hdr, "opaque");
        if (realm == null || nonce == null) return null;
        String ha1 = md5(user + ":" + realm + ":" + pass), ha2 = md5(r.method + ":" + r.uri), tail = "", resp;
        if (qop != null) {
            String cnonce = rand(16);
            resp = md5(ha1 + ":" + nonce + ":00000001:" + cnonce + ":auth:" + ha2);
            tail = ", qop=auth, nc=00000001, cnonce=\"" + cnonce + "\"";
        } else resp = md5(ha1 + ":" + nonce + ":" + ha2);
        return (m.code == 407 ? "Proxy-Authorization" : "Authorization") + ": Digest username=\"" + user + "\", realm=\"" + realm
                + "\", nonce=\"" + nonce + "\", uri=\"" + r.uri + "\", response=\"" + resp + "\", algorithm=MD5"
                + (opaque == null ? "" : ", opaque=\"" + opaque + "\"") + tail + "\r\n";
    }

    private static String attr(String s, String k) {
        Matcher m = Pattern.compile("(?i)(?:^|[\\s,])" + k + "\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))").matcher(s);
        return m.find() ? (m.group(1) != null ? m.group(1) : m.group(2)) : null;
    }

    private static String uriOf(String h, String def) {
        Matcher m = Pattern.compile("<([^>]+)>").matcher(h);
        if (m.find()) return m.group(1);
        return h.startsWith("sip:") ? h.split(";")[0].trim() : def;
    }

    private String newBranch() { return "z9hG4bK" + rand(16); }

    private String rand(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append("0123456789abcdef".charAt(rnd.nextInt(16)));
        return b.toString();
    }

    private static String md5(String s) {
        try {
            StringBuilder b = new StringBuilder();
            for (byte x : MessageDigest.getInstance("MD5").digest(s.getBytes(UTF8))) b.append(String.format(Locale.ROOT, "%02x", x & 0xFF));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** یک پیام SIP تجزیه‌شده */
    private static final class Msg {
        private static final String[][] COMPACT = {{"v", "via"}, {"f", "from"}, {"t", "to"}, {"i", "call-id"}, {"m", "contact"}, {"l", "content-length"}, {"c", "content-type"}};
        final Map<String, List<String>> h = new HashMap<>();
        final String body;
        String method = "", uri = "";
        int code;

        Msg(String raw) {
            int e = raw.indexOf("\r\n\r\n");
            body = e < 0 ? "" : raw.substring(e + 4);
            String[] ls = (e < 0 ? raw : raw.substring(0, e)).split("\r\n(?![ \t])");
            String[] first = ls[0].split(" ");
            if (ls[0].startsWith("SIP/2.0 ")) code = Integer.parseInt(first[1]); else { method = first[0]; if (first.length > 1) uri = first[1]; }
            for (int i = 1; i < ls.length; i++) {
                int c = ls[i].indexOf(':');
                if (c < 0) continue;
                String k = ls[i].substring(0, c).trim().toLowerCase(Locale.ROOT);
                for (String[] s : COMPACT) if (s[0].equals(k)) k = s[1];
                List<String> l = h.get(k);
                if (l == null) h.put(k, l = new ArrayList<>());
                l.add(ls[i].substring(c + 1).trim());
            }
        }

        List<String> all(String k) { List<String> l = h.get(k); return l == null ? new ArrayList<String>() : l; }
        String get(String k) { List<String> l = h.get(k); return l == null ? "" : l.get(0); }

        /** چالش Digest با MD5 (ممکن است سرور چند الگوریتم پیشنهاد کند) */
        String challenge() {
            for (String v : all(code == 407 ? "proxy-authenticate" : "www-authenticate")) {
                String a = attr(v, "algorithm");
                if (a == null || "MD5".equalsIgnoreCase(a)) return v;
            }
            return "";
        }
    }
}
