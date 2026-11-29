package com.ima.localreader;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class OnlineActivity extends Activity {
    private static final String[] ALLOWED_HOSTS = {
            "standardebooks.org", "www.mirrorservice.org", "mirror.csclub.uwaterloo.ca"
    };

    private List<JSONObject> all = new ArrayList<>();
    private List<JSONObject> shown = new ArrayList<>();
    private ArrayAdapter<JSONObject> adapter;
    private File booksDir;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        booksDir = new File(getFilesDir(), "books");
        booksDir.mkdirs();

        try {
            String json = TextEncoder.decode(TextEncoder.readBytes(getAssets().open("catalog.json")));
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) all.add(arr.getJSONObject(i));
        } catch (Exception e) {
            Toast.makeText(this, "书单读取失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF7F1E3);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setPadding(8, 12, 8, 8);
        Button back = new Button(this);
        back.setText("‹ 书架");
        back.setBackgroundColor(0x00000000);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(0, -2, 0.8f));
        final EditText search = new EditText(this);
        search.setHint("搜索书名 / 作者");
        search.setSingleLine(true);
        top.addView(search, new LinearLayout.LayoutParams(0, -2, 2.4f));
        Button info = new Button(this);
        info.setText("书源");
        info.setBackgroundColor(0x00000000);
        info.setOnClickListener(v -> new AlertDialog.Builder(OnlineActivity.this)
                .setTitle("合法书源说明")
                .setMessage("仅接入以下公版书源：\n\n1. Standard Ebooks（志愿者精校，整本 EPUB 释入公有领域）\n2. Project Gutenberg 机构镜像（滑铁卢大学 / 英国 MirrorService），TXT 逐本校验 LICENSE.txt\n\n不含盗版站、借阅书、版权不明来源。所有书均为美国公版，其他法域请自行确认。")
                .setPositiveButton("知道了", null).show());
        top.addView(info, new LinearLayout.LayoutParams(0, -2, 0.8f));
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView tip = new TextView(this);
        tip.setText("共 " + all.size() + " 本公版书 · 点击下载到书架");
        tip.setTextSize(12);
        tip.setTextColor(0xFF8A8578);
        tip.setPadding(24, 0, 24, 8);
        root.addView(tip, new LinearLayout.LayoutParams(-1, -2));

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<JSONObject>(this, android.R.layout.simple_list_item_2, android.R.id.text1, shown) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView;
                if (v == null) v = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, null);
                TextView t1 = v.findViewById(android.R.id.text1);
                TextView t2 = v.findViewById(android.R.id.text2);
                JSONObject b = getItem(position);
                t1.setText(b.optString("title", "未命名"));
                t1.setTextSize(16);
                t1.setTextColor(0xFF2B2B2B);
                t2.setText(b.optString("author", "") + " · " + b.optString("source", "") + " · " + b.optString("format", "").toUpperCase());
                t2.setTextSize(12);
                t2.setTextColor(0xFF8A8578);
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> confirm(shown.get(pos)));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable s) {
                filter(s.toString().trim().toLowerCase());
            }
        });
        filter("");
        setContentView(root);
    }

    private void filter(String q) {
        shown.clear();
        for (JSONObject b : all) {
            String hay = (b.optString("title", "") + " " + b.optString("author", "")).toLowerCase();
            if (q.isEmpty() || hay.contains(q)) shown.add(b);
        }
        adapter.notifyDataSetChanged();
    }

    private void confirm(JSONObject b) {
        String msg = b.optString("title", "") + "\n" + b.optString("author", "")
                + "\n来源：" + b.optString("source", "")
                + "\n许可：" + b.optString("license", "");
        new AlertDialog.Builder(this).setTitle("下载这本书？").setMessage(msg)
                .setPositiveButton("下载到书架", (d, w) -> download(b))
                .setNegativeButton("取消", null).show();
    }

    private void download(final JSONObject b) {
        final ProgressDialog pd = ProgressDialog.show(this, "下载中", b.optString("title", ""), true, false);
        new Thread(() -> {
            try {
                String url = b.getString("url");
                checkHost(url);
                String licenseUrl = b.optString("licenseUrl", "");
                if (!licenseUrl.isEmpty()) {
                    checkHost(licenseUrl);
                    String lic = TextEncoder.decode(readUrl(licenseUrl));
                    if (!lic.contains("PUBLIC DOMAIN IN THE UNITED STATES")) {
                        throw new Exception("版权校验未通过，已取消");
                    }
                }
                byte[] data = readUrl(url);
                String format = b.optString("format", "txt");
                if ("epub".equals(format)) {
                    if (data.length < 4 || data[0] != 'P' || data[1] != 'K') throw new Exception("EPUB 格式校验失败");
                } else {
                    if (TextEncoder.decode(data).length() < 1000) throw new Exception("TXT 内容异常");
                }
                String id = String.valueOf(System.currentTimeMillis());
                File dest = new File(booksDir, id + "." + format);
                FileOutputStream fos = new FileOutputStream(dest);
                fos.write(data);
                fos.close();
                Book book = new Book();
                book.id = id;
                book.title = b.optString("title", "未命名");
                book.file = dest.getName();
                book.format = format;
                book.chapter = 0;
                book.ratio = 0;
                book.updated = System.currentTimeMillis();
                List<Book> books = BookStore.load(OnlineActivity.this);
                books.add(0, book);
                BookStore.save(OnlineActivity.this, books);
                runOnUiThread(() -> {
                    pd.dismiss();
                    Toast.makeText(OnlineActivity.this, "已加入书架：" + book.title, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                final String err = e.getMessage() == null ? "未知错误" : e.getMessage();
                runOnUiThread(() -> {
                    pd.dismiss();
                    new AlertDialog.Builder(OnlineActivity.this).setTitle("下载失败")
                            .setMessage(err).setPositiveButton("关闭", null).show();
                });
            }
        }).start();
    }

    private void checkHost(String url) throws Exception {
        String host = new URL(url).getHost();
        for (String h : ALLOWED_HOSTS) if (h.equals(host)) return;
        throw new Exception("来源不在白名单内：" + host);
    }

    private byte[] readUrl(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "LocalReader/1.1");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
        checkHost(conn.getURL().toString());
        byte[] data = TextEncoder.readBytes(conn.getInputStream());
        conn.disconnect();
        return data;
    }
}
