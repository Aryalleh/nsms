// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
package ir.nsms.app.sip;

import android.media.AudioManager;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * کلاینت SIP کمینه (UDP) برای اتصال nsms به Asterisk: ثبت‌نام (REGISTER با احراز
 * هویت Digest)، تماس خروجی (INVITE)، تماس ورودی، و قطع (BYE). رسانه G.711 با
 * RtpSession. برای مسیر مستقیم UDP (تیل‌اسکیل) طراحی شده؛ transaction ساده است.
 */
public final class SipClient {
    public interface Listener { void onEvent(String state, String info); }

    private final String host, user, pass, domain;
    private final int port;
    private final AudioManager audio;
    private final Listener listener;

    private DatagramSocket sock;
    private InetAddress serverAddr;
    private String localIp;
    private int localPort;
    private volatile boolean running;
    private Thread rxThread, regThread;

    private final Random rnd = new Random();
    private String regCallId, fromTag;
    private int cseq = 1;

    // تماس جاری
    private String callId, callFromTag, callToTag, callToUri, callViaBranch;
    private int callCseq;
    private RtpSession rtp;
    private DatagramSocket rtpSock;
    private int rtpLocalPort;
    private boolean inboundCall;
    private String lastAuthHeaderName; // WWW-Authenticate / Proxy-Authenticate

    public SipClient(String host, int port, String user, String pass, AudioManager audio, Listener l) {
        this.host = host; this.port = port <= 0 ? 5060 : port;
        this.user = user; this.pass = pass; this.domain = host;
        this.audio = audio; this.listener = l;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        new Thread(() -> {
            try {
                serverAddr = InetAddress.getByName(host);
                sock = new DatagramSocket();
                // آدرس محلی برای Via/Contact/SDP
                DatagramSocket probe = new DatagramSocket();
                probe.connect(serverAddr, port);
                localIp = probe.getLocalAddress().getHostAddress();
                probe.close();
                localPort = sock.getLocalPort();
                regCallId = rand(16) + "@" + localIp;
                fromTag = rand(8);
                rxThread = new Thread(this::recvLoop, "sip-rx");
                rxThread.setDaemon(true);
                rxThread.start();
                sendRegister(null);
                startRegLoop();
            } catch (Throwable t) {
                emit("error", String.valueOf(t.getMessage()));
                running = false;
            }
        }, "sip-start").start();
    }

    public synchronized void stop() {
        running = false;
        try { if (rtp != null) rtp.stop(audio); } catch (Throwable ignored) {}
        rtp = null;
        try { sendRegister("0"); } catch (Throwable ignored) {}   // unregister
        try { if (sock != null) sock.close(); } catch (Throwable ignored) {}
        emit("unregistered", "");
    }

    // ---------------------------------------------------------------- REGISTER

    private void startRegLoop() {
        regThread = new Thread(() -> {
            while (running) {
                try { Thread.sleep(45000); } catch (InterruptedException e) { return; }
                if (running) try { sendRegister(null); } catch (Throwable ignored) {}
            }
        }, "sip-reg");
        regThread.setDaemon(true);
        regThread.start();
    }

    private void sendRegister(String expiresOverride) {
        String branch = "z9hG4bK" + rand(10);
        int cs = cseq++;
        String uri = "sip:" + domain;
        String exp = expiresOverride != null ? expiresOverride : "120";
        StringBuilder m = new StringBuilder();
        m.append("REGISTER ").append(uri).append(" SIP/2.0\r\n");
        m.append(via(branch));
        m.append("Max-Forwards: 70\r\n");
        m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(fromTag).append("\r\n");
        m.append("To: <sip:").append(user).append("@").append(domain).append(">\r\n");
        m.append("Call-ID: ").append(regCallId).append("\r\n");
        m.append("CSeq: ").append(cs).append(" REGISTER\r\n");
        m.append("Contact: <sip:").append(user).append("@").append(localIp).append(":").append(localPort).append(">\r\n");
        m.append("Expires: ").append(exp).append("\r\n");
        m.append("User-Agent: nsms\r\n");
        m.append("Content-Length: 0\r\n\r\n");
        send(m.toString());
    }

    // ---------------------------------------------------------------- calls

    public synchronized void call(String number) {
        if (!running) { emit("error", "not registered"); return; }
        try {
            callId = rand(16) + "@" + localIp;
            callFromTag = rand(8);
            callToTag = null;
            callCseq = cseq++;
            callToUri = "sip:" + number + "@" + domain;
            callViaBranch = "z9hG4bK" + rand(10);
            inboundCall = false;
            openRtpSock();
            sendInvite(null, number);
            emit("calling", number);
        } catch (Throwable t) { emit("error", String.valueOf(t.getMessage())); }
    }

    private void sendInvite(String auth, String number) {
        String sdp = buildSdp(rtpLocalPort);
        StringBuilder m = new StringBuilder();
        m.append("INVITE ").append(callToUri).append(" SIP/2.0\r\n");
        m.append(via(callViaBranch));
        m.append("Max-Forwards: 70\r\n");
        m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(callFromTag).append("\r\n");
        m.append("To: <").append(callToUri).append(">\r\n");
        m.append("Call-ID: ").append(callId).append("\r\n");
        m.append("CSeq: ").append(callCseq).append(" INVITE\r\n");
        m.append("Contact: <sip:").append(user).append("@").append(localIp).append(":").append(localPort).append(">\r\n");
        if (auth != null) m.append(auth);
        m.append("User-Agent: nsms\r\n");
        m.append("Content-Type: application/sdp\r\n");
        m.append("Content-Length: ").append(sdp.getBytes().length).append("\r\n\r\n");
        m.append(sdp);
        send(m.toString());
    }

    public synchronized void answer() {
        if (callId == null || !inboundCall) return;
        send200Invite();
        startRtp();
        emit("incall", "");
    }

    public synchronized void hangup() {
        if (callId == null) { emit("ended", ""); return; }
        try {
            if (rtp != null) { rtp.stop(audio); rtp = null; }
            try { if (rtpSock != null && !rtpSock.isClosed()) rtpSock.close(); } catch (Throwable ignored) {}
            rtpSock = null;
            // BYE
            int cs = cseq++;
            String branch = "z9hG4bK" + rand(10);
            StringBuilder m = new StringBuilder();
            m.append("BYE ").append(callToUri).append(" SIP/2.0\r\n");
            m.append(via(branch));
            m.append("Max-Forwards: 70\r\n");
            m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(callFromTag).append("\r\n");
            m.append("To: <").append(callToUri).append(">").append(callToTag != null ? ";tag=" + callToTag : "").append("\r\n");
            m.append("Call-ID: ").append(callId).append("\r\n");
            m.append("CSeq: ").append(cs).append(" BYE\r\n");
            m.append("Content-Length: 0\r\n\r\n");
            send(m.toString());
        } catch (Throwable ignored) {}
        callId = null;
        emit("ended", "");
    }

    // ---------------------------------------------------------------- receive

    private void recvLoop() {
        byte[] buf = new byte[4096];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        while (running) {
            try { sock.receive(p); } catch (Throwable t) { if (!running) break; else continue; }
            String msg = new String(buf, 0, p.getLength());
            try { handle(msg); } catch (Throwable ignored) {}
        }
    }

    private void handle(String msg) {
        String first = line(msg, 0);
        Map<String, String> h = headers(msg);
        String body = body(msg);
        if (first.startsWith("SIP/2.0")) {
            int code = Integer.parseInt(first.split(" ")[1]);
            String cseqLine = h.getOrDefault("cseq", "");
            if (cseqLine.endsWith("REGISTER")) handleRegResp(code, h);
            else if (cseqLine.endsWith("INVITE")) handleInviteResp(code, h, body);
            return;
        }
        // request
        String method = first.split(" ")[0];
        if ("INVITE".equals(method)) handleIncoming(h, body, msg);
        else if ("BYE".equals(method)) { reply(h, 200, "OK", msg); endCall(); }
        else if ("CANCEL".equals(method)) { reply(h, 200, "OK", msg); endCall(); }
        else if ("OPTIONS".equals(method)) reply(h, 200, "OK", msg);
        else if ("ACK".equals(method)) { /* established */ }
    }

    private void handleRegResp(int code, Map<String, String> h) {
        if (code == 401 || code == 407) {
            String auth = authFor("REGISTER", "sip:" + domain, h);
            if (auth == null) { emit("error", "auth failed"); return; }
            String branch = "z9hG4bK" + rand(10);
            int cs = cseq++;
            StringBuilder m = new StringBuilder();
            m.append("REGISTER sip:").append(domain).append(" SIP/2.0\r\n");
            m.append(via(branch)).append("Max-Forwards: 70\r\n");
            m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(fromTag).append("\r\n");
            m.append("To: <sip:").append(user).append("@").append(domain).append(">\r\n");
            m.append("Call-ID: ").append(regCallId).append("\r\n");
            m.append("CSeq: ").append(cs).append(" REGISTER\r\n");
            m.append("Contact: <sip:").append(user).append("@").append(localIp).append(":").append(localPort).append(">\r\n");
            m.append(auth);
            m.append("Expires: 120\r\nUser-Agent: nsms\r\nContent-Length: 0\r\n\r\n");
            send(m.toString());
        } else if (code == 200) {
            emit("registered", "");
        } else if (code >= 400) {
            emit("error", "register " + code);
        }
    }

    private void handleInviteResp(int code, Map<String, String> h, String body) {
        String to = h.getOrDefault("to", "");
        Matcher tt = Pattern.compile("tag=([^;\\s]+)").matcher(to);
        if (tt.find()) callToTag = tt.group(1);
        if (code == 401 || code == 407) {
            String auth = authFor("INVITE", callToUri, h);
            callCseq = cseq++;
            callViaBranch = "z9hG4bK" + rand(10);
            // ACK the error, then re-INVITE with auth
            ackError(h);
            if (auth != null) sendInvite(auth, null);
        } else if (code == 180 || code == 183) {
            emit("ringing", "");
        } else if (code == 200) {
            parseRemoteSdp(body);
            sendAck();
            startRtp();
            emit("incall", "");
        } else if (code >= 400) {
            sendAck();
            endCall();
            emit("ended", "code " + code);
        }
    }

    private void handleIncoming(Map<String, String> h, String body, String raw) {
        callId = h.getOrDefault("call-id", "");
        callFromTag = rand(8);
        String from = h.getOrDefault("from", "");
        Matcher ft = Pattern.compile("tag=([^;\\s]+)").matcher(from);
        callToTag = callFromTag; // our tag toward caller
        callToUri = contactUri(h.getOrDefault("contact", from));
        inboundCall = true;
        storeInviteDialog(h);
        parseRemoteSdp(body);
        openRtpSock();
        reply(h, 180, "Ringing", raw);
        String caller = displayNumber(from);
        emit("incoming", caller);
    }

    // ---------------------------------------------------------------- media/SDP

    private String remoteRtpIp; private int remoteRtpPort; private int remotePayload;
    private Map<String, String> inviteDialog = new HashMap<>();

    private void storeInviteDialog(Map<String, String> h) {
        inviteDialog.clear();
        inviteDialog.put("via", h.getOrDefault("via", ""));
        inviteDialog.put("from", h.getOrDefault("from", ""));
        inviteDialog.put("to", h.getOrDefault("to", ""));
        inviteDialog.put("cseq", h.getOrDefault("cseq", "1 INVITE"));
    }

    private void parseRemoteSdp(String sdp) {
        if (sdp == null) return;
        Matcher c = Pattern.compile("c=IN IP4 ([0-9.]+)").matcher(sdp);
        if (c.find()) remoteRtpIp = c.group(1);
        Matcher mm = Pattern.compile("m=audio (\\d+) RTP/AVP ([\\d ]+)").matcher(sdp);
        if (mm.find()) {
            remoteRtpPort = Integer.parseInt(mm.group(1));
            String[] pts = mm.group(2).trim().split(" ");
            remotePayload = 0;
            for (String s : pts) { int v = Integer.parseInt(s.trim()); if (v == 0 || v == 8) { remotePayload = v; break; } }
        }
    }

    private void openRtpSock() {
        try {
            if (rtpSock == null || rtpSock.isClosed()) {
                rtpSock = new DatagramSocket();
                rtpLocalPort = rtpSock.getLocalPort();
            }
        } catch (Throwable t) { emit("error", "rtp socket"); }
    }

    private String buildSdp(int rtpPort) {
        long sid = Math.abs(rnd.nextLong()) % 1000000000L;
        return "v=0\r\n" +
                "o=- " + sid + " " + sid + " IN IP4 " + localIp + "\r\n" +
                "s=nsms\r\n" +
                "c=IN IP4 " + localIp + "\r\n" +
                "t=0 0\r\n" +
                "m=audio " + rtpPort + " RTP/AVP 0 8\r\n" +
                "a=rtpmap:0 PCMU/8000\r\n" +
                "a=rtpmap:8 PCMA/8000\r\n" +
                "a=sendrecv\r\n";
    }

    private void startRtp() {
        if (remoteRtpIp == null || rtpSock == null) { emit("error", "no media"); return; }
        try {
            rtp = new RtpSession(rtpSock, InetAddress.getByName(remoteRtpIp), remoteRtpPort, remotePayload);
            rtp.start(audio);
        } catch (Throwable t) { emit("error", "media " + t.getMessage()); }
    }

    private void send200Invite() {
        String sdp = buildSdp(rtpLocalPort);
        StringBuilder m = new StringBuilder();
        m.append("SIP/2.0 200 OK\r\n");
        m.append(inviteDialog.get("via")).append("\r\n");
        m.append("From: ").append(inviteDialog.get("from")).append("\r\n");
        m.append("To: ").append(inviteDialog.get("to")).append(";tag=").append(callToTag).append("\r\n");
        m.append("Call-ID: ").append(callId).append("\r\n");
        m.append("CSeq: ").append(inviteDialog.get("cseq")).append("\r\n");
        m.append("Contact: <sip:").append(user).append("@").append(localIp).append(":").append(localPort).append(">\r\n");
        m.append("Content-Type: application/sdp\r\n");
        m.append("Content-Length: ").append(sdp.getBytes().length).append("\r\n\r\n");
        m.append(sdp);
        send(m.toString());
    }

    private void sendAck() {
        String branch = "z9hG4bK" + rand(10);
        StringBuilder m = new StringBuilder();
        m.append("ACK ").append(callToUri).append(" SIP/2.0\r\n");
        m.append(via(branch)).append("Max-Forwards: 70\r\n");
        m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(callFromTag).append("\r\n");
        m.append("To: <").append(callToUri).append(">").append(callToTag != null ? ";tag=" + callToTag : "").append("\r\n");
        m.append("Call-ID: ").append(callId).append("\r\n");
        m.append("CSeq: ").append(callCseq).append(" ACK\r\n");
        m.append("Content-Length: 0\r\n\r\n");
        send(m.toString());
    }

    private void ackError(Map<String, String> h) {
        StringBuilder m = new StringBuilder();
        m.append("ACK ").append(callToUri).append(" SIP/2.0\r\n");
        m.append(via(callViaBranch)).append("Max-Forwards: 70\r\n");
        m.append("From: <sip:").append(user).append("@").append(domain).append(">;tag=").append(callFromTag).append("\r\n");
        m.append("To: ").append(h.getOrDefault("to", "")).append("\r\n");
        m.append("Call-ID: ").append(callId).append("\r\n");
        m.append("CSeq: ").append(callCseq).append(" ACK\r\n");
        m.append("Content-Length: 0\r\n\r\n");
        send(m.toString());
    }

    private void reply(Map<String, String> h, int code, String reason, String raw) {
        StringBuilder m = new StringBuilder();
        m.append("SIP/2.0 ").append(code).append(" ").append(reason).append("\r\n");
        m.append("Via: ").append(h.getOrDefault("via", "")).append("\r\n");
        m.append("From: ").append(h.getOrDefault("from", "")).append("\r\n");
        m.append("To: ").append(h.getOrDefault("to", "")).append(code >= 180 && code < 300 && inboundCall ? ";tag=" + callToTag : "").append("\r\n");
        m.append("Call-ID: ").append(h.getOrDefault("call-id", "")).append("\r\n");
        m.append("CSeq: ").append(h.getOrDefault("cseq", "")).append("\r\n");
        m.append("Content-Length: 0\r\n\r\n");
        send(m.toString());
    }

    private void endCall() {
        if (rtp != null) { try { rtp.stop(audio); } catch (Throwable ignored) {} rtp = null; }
        try { if (rtpSock != null && !rtpSock.isClosed()) rtpSock.close(); } catch (Throwable ignored) {}
        rtpSock = null;
        callId = null;
        emit("ended", "");
    }

    // ---------------------------------------------------------------- helpers

    private String via(String branch) {
        return "Via: SIP/2.0/UDP " + localIp + ":" + localPort + ";branch=" + branch + ";rport\r\n";
    }

    private String authFor(String method, String uri, Map<String, String> h) {
        String hdr = h.get("www-authenticate");
        String respHeader = "Authorization: ";
        if (hdr == null) { hdr = h.get("proxy-authenticate"); respHeader = "Proxy-Authorization: "; }
        if (hdr == null) return null;
        String realm = attr(hdr, "realm"), nonce = attr(hdr, "nonce"), qop = attr(hdr, "qop"), opaque = attr(hdr, "opaque");
        String ha1 = md5(user + ":" + realm + ":" + pass);
        String ha2 = md5(method + ":" + uri);
        String response, extra = "";
        if (qop != null && qop.contains("auth")) {
            String nc = "00000001", cnonce = rand(8);
            response = md5(ha1 + ":" + nonce + ":" + nc + ":" + cnonce + ":auth:" + ha2);
            extra = ", qop=auth, nc=" + nc + ", cnonce=\"" + cnonce + "\"";
        } else {
            response = md5(ha1 + ":" + nonce + ":" + ha2);
        }
        return respHeader + "Digest username=\"" + user + "\", realm=\"" + realm + "\", nonce=\"" + nonce +
                "\", uri=\"" + uri + "\", response=\"" + response + "\", algorithm=MD5" +
                (opaque != null ? ", opaque=\"" + opaque + "\"" : "") + extra + "\r\n";
    }

    private static String attr(String s, String k) {
        Matcher m = Pattern.compile(k + "=\"?([^\",]+)\"?").matcher(s);
        return m.find() ? m.group(1) : null;
    }

    private static String contactUri(String s) {
        Matcher m = Pattern.compile("<([^>]+)>").matcher(s);
        if (m.find()) return m.group(1);
        return s.trim();
    }

    private static String displayNumber(String from) {
        Matcher m = Pattern.compile("sip:([^@>]+)@").matcher(from);
        return m.find() ? m.group(1) : from;
    }

    private void send(String msg) {
        try {
            byte[] b = msg.getBytes();
            sock.send(new DatagramPacket(b, b.length, serverAddr, port));
        } catch (Throwable t) { emit("error", String.valueOf(t.getMessage())); }
    }

    private void emit(String state, String info) { if (listener != null) listener.onEvent(state, info); }

    private String rand(int n) {
        String c = "0123456789abcdef";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(c.charAt(rnd.nextInt(c.length())));
        return b.toString();
    }

    private static String line(String msg, int i) {
        String[] ls = msg.split("\r\n");
        return i < ls.length ? ls[i] : "";
    }

    private static Map<String, String> headers(String msg) {
        Map<String, String> h = new HashMap<>();
        String[] ls = msg.split("\r\n");
        for (int i = 1; i < ls.length; i++) {
            if (ls[i].isEmpty()) break;
            int c = ls[i].indexOf(':');
            if (c < 0) continue;
            String k = ls[i].substring(0, c).trim().toLowerCase(Locale.ROOT);
            String v = ls[i].substring(c + 1).trim();
            if (!h.containsKey(k)) h.put(k, v);
        }
        return h;
    }

    private static String body(String msg) {
        int i = msg.indexOf("\r\n\r\n");
        return i < 0 ? "" : msg.substring(i + 4);
    }

    private static String md5(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }
}
