package ir.nsms.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** اپ ساده ارسال پیامک با وب‌سرویس قالب (pattern) نواتل. */
public class MainActivity extends Activity {

    private static final String API_URL = "https://navaphone.com/sms/api/v2/send/pattern";
    private static final Pattern PHONE_RE = Pattern.compile("^(98\\d{10}|09\\d{9}|9\\d{9})$");
    private static final int PRIMARY = Color.rgb(47, 111, 237);
    private static final int OK_COLOR = Color.rgb(21, 122, 66);
    private static final int ERR_COLOR = Color.rgb(180, 35, 35);

    private EditText apiKey, srcPhone, templateId, subject, phones;
    private CheckBox bearer;
    private LinearLayout paramsBox, resultBox;
    private Button sendBtn;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("nsms", MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        scroll.addView(root);

        root.addView(label("کلید API"));
        apiKey = input("کلید API پنل نواتل", true);
        apiKey.setTransformationMethod(PasswordTransformationMethod.getInstance());
        root.addView(apiKey);
        bearer = new CheckBox(this);
        bearer.setText("افزودن پیشوند Bearer به کلید");
        root.addView(bearer);

        root.addView(label("شماره مبدا"));
        srcPhone = input("982182800000", true);
        srcPhone.setInputType(InputType.TYPE_CLASS_PHONE);
        root.addView(srcPhone);

        root.addView(label("شناسه قالب"));
        templateId = input("9999", true);
        templateId.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(templateId);

        root.addView(label("موضوع (اختیاری)"));
        subject = input("موضوع", false);
        root.addView(subject);

        root.addView(label("شماره(های) مقصد"));
        phones = input("09121234567", true);
        phones.setInputType(InputType.TYPE_CLASS_PHONE | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        phones.setSingleLine(false);
        phones.setMinLines(3);
        phones.setGravity(Gravity.TOP | Gravity.LEFT);
        root.addView(phones);
        root.addView(hint("هر شماره در یک خط یا با کاما جدا شود. فرمت‌ها: 09xxxxxxxxx، 9xxxxxxxxx، 98xxxxxxxxxx"));

        root.addView(label("متغیرهای قالب (بدون #)"));
        paramsBox = new LinearLayout(this);
        paramsBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(paramsBox);
        Button addParam = new Button(this);
        addParam.setText("+ افزودن متغیر");
        addParam.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { addParamRow("", ""); } });
        root.addView(addParam, wrap());

        sendBtn = new Button(this);
        sendBtn.setText("ارسال");
        sendBtn.setTextColor(Color.WHITE);
        sendBtn.setTextSize(17);
        sendBtn.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PRIMARY);
        bg.setCornerRadius(dp(8));
        sendBtn.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(20);
        sendBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { onSend(); } });
        root.addView(sendBtn, lp);

        resultBox = new LinearLayout(this);
        resultBox.setOrientation(LinearLayout.VERTICAL);
        resultBox.setPadding(0, dp(12), 0, 0);
        root.addView(resultBox);

        setContentView(scroll);

        // بازیابی مقادیر ذخیره‌شده
        apiKey.setText(prefs.getString("api_key", ""));
        bearer.setChecked(prefs.getBoolean("bearer", false));
        srcPhone.setText(prefs.getString("src_phone", ""));
        templateId.setText(prefs.getString("template_id", ""));
        String saved = prefs.getString("params", "");
        try {
            JSONArray arr = new JSONArray(saved);
            for (int i = 0; i < arr.length(); i++) {
                addParamRow(arr.getJSONObject(i).optString("name"), "");
            }
        } catch (Exception ignored) { }
        if (paramsBox.getChildCount() == 0) addParamRow("", "");
    }

    // ---------- UI helpers ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(12), 0, dp(4));
        return t;
    }

    private TextView hint(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(Color.GRAY);
        return t;
    }

    private EditText input(String hint, boolean ltr) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        if (ltr) {
            e.setTextDirection(View.TEXT_DIRECTION_LTR);
            e.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        }
        return e;
    }

    private void addParamRow(String name, String value) {
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        EditText n = input("نام (مثلاً name)", true);
        n.setText(name);
        EditText v = input("مقدار", false);
        v.setText(value);
        Button rm = new Button(this);
        rm.setText("✕");
        rm.setTextColor(ERR_COLOR);
        rm.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { paramsBox.removeView(row); } });
        row.addView(n, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(v, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
        row.addView(rm, new LinearLayout.LayoutParams(dp(48), LinearLayout.LayoutParams.WRAP_CONTENT));
        paramsBox.addView(row);
    }

    private void showMessage(String text, boolean ok) {
        resultBox.removeAllViews();
        addResultLine(text, ok, true);
    }

    private void addResultLine(String text, boolean ok, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ok ? OK_COLOR : ERR_COLOR);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        t.setTextIsSelectable(true);
        resultBox.addView(t);
    }

    // ---------- Logic ----------

    /** تبدیل ارقام فارسی/عربی به انگلیسی و حذف فاصله و نویسه‌های اضافه. */
    static String normalizeDigits(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= '۰' && c <= '۹') b.append((char) ('0' + (c - '۰')));
            else if (c >= '٠' && c <= '٩') b.append((char) ('0' + (c - '٠')));
            else if (Character.isWhitespace(c) || c == '-' || c == '(' || c == ')' || c == '+') continue;
            else b.append(c);
        }
        return b.toString();
    }

    static String codeMeaning(int code) {
        switch (code) {
            case 200: return "موفق";
            case 1000: return "گیرنده‌ای وجود ندارد یا همه‌ی گیرنده‌ها مسدود شده‌اند";
            case 1001: return "موجودی کافی نیست";
            case 1002: return "شماره مقصد معتبر نیست";
            case 1003: return "فرمت فایل اشتباه است";
            case 1005: return "تعداد درخواست‌ها برای این شماره از سقف ساعتی بیشتر شده";
            case 1006: return "قبلاً برای این شماره‌ی مقصد کد OTP ارسال شده";
            case 1007: return "قالب وجود ندارد";
            case 500: return "خطای سرور";
            default: return null;
        }
    }

    private void onSend() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(sendBtn.getWindowToken(), 0);

        final String key = apiKey.getText().toString().trim();
        final String src = normalizeDigits(srcPhone.getText().toString());
        final String tpl = normalizeDigits(templateId.getText().toString());
        final String subj = subject.getText().toString().trim();

        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String part : phones.getText().toString().split("[\\n,،;]+")) {
            String n = normalizeDigits(part);
            if (!n.isEmpty()) set.add(n);
        }
        final List<String> targets = new ArrayList<>(set);

        final JSONArray params = new JSONArray();
        JSONArray paramNames = new JSONArray();
        try {
            for (int i = 0; i < paramsBox.getChildCount(); i++) {
                LinearLayout row = (LinearLayout) paramsBox.getChildAt(i);
                String name = ((EditText) row.getChildAt(0)).getText().toString().trim()
                        .replaceAll("^#|#$", "");
                String value = ((EditText) row.getChildAt(1)).getText().toString();
                if (name.isEmpty()) continue;
                params.put(new JSONObject().put("name", name).put("value", value));
                paramNames.put(new JSONObject().put("name", name));
            }
        } catch (Exception ignored) { }

        if (key.isEmpty()) { showMessage("کلید API را وارد کنید.", false); return; }
        if (src.isEmpty()) { showMessage("شماره مبدا را وارد کنید.", false); return; }
        if (!tpl.matches("\\d+") || tpl.length() > 9) { showMessage("شناسه قالب باید عدد باشد.", false); return; }
        if (targets.isEmpty()) { showMessage("حداقل یک شماره مقصد وارد کنید.", false); return; }
        List<String> bad = new ArrayList<>();
        for (String t : targets) if (!PHONE_RE.matcher(t).matches()) bad.add(t);
        if (!bad.isEmpty()) { showMessage("شماره نامعتبر: " + android.text.TextUtils.join("، ", bad), false); return; }

        prefs.edit()
                .putString("api_key", key)
                .putBoolean("bearer", bearer.isChecked())
                .putString("src_phone", src)
                .putString("template_id", tpl)
                .putString("params", paramNames.toString())
                .apply();

        final String auth = bearer.isChecked() ? "Bearer " + key : key;
        final int templateIdInt = Integer.parseInt(tpl);
        sendBtn.setEnabled(false);
        sendBtn.setText("در حال ارسال...");
        showMessage("در حال ارسال به " + targets.size() + " شماره...", true);

        new Thread(new Runnable() { public void run() {
            final List<String[]> results = new ArrayList<>(); // phone, ok, text
            int success = 0;
            for (String phone : targets) {
                String[] r = sendOne(auth, src, subj, templateIdInt, phone, params);
                if ("1".equals(r[1])) success++;
                results.add(r);
            }
            final int ok = success;
            runOnUiThread(new Runnable() { public void run() {
                sendBtn.setEnabled(true);
                sendBtn.setText("ارسال");
                resultBox.removeAllViews();
                addResultLine("ارسال " + ok + " از " + results.size() + " پیامک موفق بود.",
                        ok == results.size(), true);
                for (String[] r : results) {
                    addResultLine("‎" + r[0] + "‏  —  " + r[2], "1".equals(r[1]), false);
                }
            } });
        } }).start();
    }

    /** ارسال یک پیامک؛ خروجی: {phone, "1"/"0", توضیح} */
    private String[] sendOne(String auth, String src, String subj, int tpl, String phone, JSONArray params) {
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("src_phone", src);
            if (!subj.isEmpty()) body.put("subject", subj);
            body.put("template_id", tpl);
            body.put("phone", phone);
            if (params.length() > 0) body.put("parameters", params);

            conn = (HttpURLConnection) new URL(API_URL).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", auth);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes("UTF-8"));
            }

            int http = conn.getResponseCode();
            InputStream is = http < 400 ? conn.getInputStream() : conn.getErrorStream();
            String text = "";
            if (is != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                is.close();
                text = bos.toString("UTF-8");
            }

            int code = http;
            String message = "";
            try {
                JSONObject json = new JSONObject(text);
                if (json.has("status")) code = json.optInt("status", http);
                else if (json.has("code")) code = json.optInt("code", http);
                message = json.optString("message", "");
            } catch (Exception e) {
                message = text.length() > 200 ? text.substring(0, 200) : text;
            }
            String meaning = codeMeaning(code);
            StringBuilder desc = new StringBuilder();
            desc.append(code == 200 ? "موفق" : "ناموفق").append(" (کد ").append(code).append(")");
            if (meaning != null && code != 200) desc.append(": ").append(meaning);
            if (!message.isEmpty() && !message.equals(meaning)) desc.append(" — ").append(message);
            if (meaning == null && message.isEmpty()) desc.append(" — HTTP ").append(http);
            return new String[]{phone, code == 200 ? "1" : "0", desc.toString()};
        } catch (Exception e) {
            return new String[]{phone, "0", "خطا در اتصال: " + e.getMessage()};
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
