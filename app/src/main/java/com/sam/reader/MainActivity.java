package com.sam.reader;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    private TextToSpeech tts;
    private EditText inputText;
    private TextView statusText;
    private boolean isReady = false;
    private volatile boolean isStopped = false;

    private Voice bestEnVoice = null;
    private Voice bestFaVoice = null;
    private boolean hasFaSupport = false;

    private final List<String[]> vocabQueue = new ArrayList<>();
    private volatile CountDownLatch currentLatch;
    private Thread playbackThread;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scrollView = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(36, 40, 36, 36);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("سام - خوانشگر دوزبانه آفلاین");
        title.setTextSize(20);
        title.setPadding(0, 0, 0, 12);
        layout.addView(title);

        statusText = new TextView(this);
        statusText.setText("در حال راه‌اندازی موتور صوتی آفلاین...");
        statusText.setPadding(0, 0, 0, 16);
        layout.addView(statusText);

        inputText = new EditText(this);
        inputText.setHint("فرمت هر خط:\nadverse | نامطلوب، مضر");
        inputText.setText(
                "adverse | نامطلوب، مضر\n" +
                "alternate | متناوب؛ جایگزین\n" +
                "biodegradable | زیست‌تجزیه‌پذیر\n" +
                "fatal | کشنده\n" +
                "incidence | میزان بروز، شیوع"
        );
        inputText.setMinLines(8);
        inputText.setGravity(Gravity.TOP | Gravity.START);
        layout.addView(inputText);

        Button btnPlay = new Button(this);
        btnPlay.setText("▶ خواندن هم‌زمان انگلیسی + فارسی");
        btnPlay.setOnClickListener(v -> startPlaybackLoop());
        layout.addView(btnPlay);

        Button btnSave = new Button(this);
        btnSave.setText("💾 ذخیره فایل صوتی (WAV)");
        btnSave.setOnClickListener(v -> exportAudioFile());
        layout.addView(btnSave);

        Button btnStop = new Button(this);
        btnStop.setText("⏹ توقف");
        btnStop.setOnClickListener(v -> stopReading());
        layout.addView(btnStop);

        scrollView.addView(layout);
        setContentView(scrollView);

        tts = new TextToSpeech(this, this);
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            detectVoicesAndLanguages();
            tts.setSpeechRate(0.92f);
            tts.setPitch(0.98f);

            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {}

                @Override
                public void onDone(String utteranceId) {
                    CountDownLatch latch = currentLatch;
                    if (latch != null) {
                        latch.countDown();
                    }
                }

                @Override
                public void onError(String utteranceId) {
                    CountDownLatch latch = currentLatch;
                    if (latch != null) {
                        latch.countDown();
                    }
                }
            });

            isReady = true;
            String faStatus = hasFaSupport
                    ? (bestFaVoice != null ? "فعال (آفلاین)" : "فعال (سیستم)")
                    : "پیدا نشد! (در تنظیمات TTS بسته فارسی نصب کنید)";
            statusText.setText("آماده | EN: " + (bestEnVoice != null ? "فعال" : "پیش‌فرض") + " | FA: " + faStatus);
        } else {
            statusText.setText("خطا در راه‌اندازی موتور TTS اندروید.");
        }
    }

    private void detectVoicesAndLanguages() {
        try {
            Locale faLocale = new Locale("fa", "IR");
            int avail = tts.isLanguageAvailable(faLocale);
            hasFaSupport = (avail == TextToSpeech.LANG_AVAILABLE
                    || avail == TextToSpeech.LANG_COUNTRY_AVAILABLE
                    || avail == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE);

            Set<Voice> voices = tts.getVoices();
            if (voices == null) return;

            int enScore = -1;
            int faScore = -1;

            for (Voice v : voices) {
                if (v.isNetworkConnectionRequired()) continue;
                Locale loc = v.getLocale();
                if (loc == null) continue;

                String lang = loc.getLanguage();
                int quality = v.getQuality();

                if ("en".equals(lang) && "US".equals(loc.getCountry())) {
                    if (quality > enScore) {
                        enScore = quality;
                        bestEnVoice = v;
                    }
                } else if ("fa".equals(lang)) {
                    hasFaSupport = true;
                    if (quality > faScore) {
                        faScore = quality;
                        bestFaVoice = v;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void startPlaybackLoop() {
        if (!isReady) {
            Toast.makeText(this, "موتور صوتی هنوز آماده نیست.", Toast.LENGTH_SHORT).show();
            return;
        }
        stopReading();

        vocabQueue.clear();
        String[] lines = inputText.getText().toString().split("\n");
        for (String line : lines) {
            String clean = line.trim();
            if (clean.isEmpty()) continue;
            if (clean.equalsIgnoreCase("English | معنی") || clean.startsWith("گروه ") || clean.contains("کتاب ششم")) {
                continue;
            }
            if (clean.contains("|")) {
                String[] parts = clean.split("\\|", 2);
                vocabQueue.add(new String[]{parts[0].trim(), parts[1].trim().replace("؛", "، ")});
            } else {
                vocabQueue.add(new String[]{clean, ""});
            }
        }

        if (vocabQueue.isEmpty()) {
            statusText.setText("متنی برای خواندن پیدا نشد.");
            return;
        }

        isStopped = false;
        playbackThread = new Thread(() -> {
            for (int i = 0; i < vocabQueue.size(); i++) {
                if (isStopped) break;

                String[] pair = vocabQueue.get(i);
                String en = pair[0];
                String fa = pair[1];
                final int idx = i + 1;
                final int total = vocabQueue.size();

                runOnUiThread(() -> statusText.setText("در حال خواندن (" + idx + "/" + total + "): " + en));

                if (!en.isEmpty()) {
                    applyEnglishVoice();
                    speakAndWait(en, "EN_" + i);
                }

                if (isStopped) break;
                sleepQuiet(350);

                if (!fa.isEmpty()) {
                    applyPersianVoice();
                    speakAndWait(fa, "FA_" + i);
                }

                if (isStopped) break;
                sleepQuiet(700);
            }

            runOnUiThread(() -> statusText.setText(isStopped ? "متوقف شد." : "خواندن کامل شد."));
        });
        playbackThread.start();
    }

    private void applyEnglishVoice() {
        if (bestEnVoice != null) {
            tts.setVoice(bestEnVoice);
        } else {
            tts.setLanguage(Locale.US);
        }
    }

    private void applyPersianVoice() {
        if (bestFaVoice != null) {
            tts.setVoice(bestFaVoice);
            return;
        }
        Locale faIR = new Locale("fa", "IR");
        int res = tts.setLanguage(faIR);
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(new Locale("fa"));
        }
    }

    private void speakAndWait(String text, String id) {
        currentLatch = new CountDownLatch(1);
        HashMap<String, String> params = new HashMap<>();
        params.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params);
        try {
            currentLatch.await(12, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private void exportAudioFile() {
        if (!isReady) return;
        String raw = inputText.getText().toString().trim();
        if (raw.isEmpty()) return;

        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = getFilesDir();
            File outFile = new File(dir, "Sam_Vocab_Audio.wav");

            String cleanForFile = raw
                    .replace("English | معنی", "")
                    .replace("|", "، معنی: ")
                    .replace("؛", "، ")
                    .replace("\n", ". ");

            applyPersianVoice();
            int result = tts.synthesizeToFile(cleanForFile, null, outFile, "EXPORT_WAV");
            if (result == TextToSpeech.SUCCESS) {
                statusText.setText("ذخیره شد در:\n" + outFile.getAbsolutePath());
                Toast.makeText(this, "فایل صوتی ذخیره شد!", Toast.LENGTH_LONG).show();
            } else {
                statusText.setText("خطا در تولید فایل صوتی.");
            }
        } catch (Exception e) {
            statusText.setText("خطا: " + e.getMessage());
        }
    }

    private void stopReading() {
        isStopped = true;
        CountDownLatch latch = currentLatch;
        if (latch != null) {
            latch.countDown();
        }
        if (tts != null) {
            tts.stop();
        }
        statusText.setText("متوقف شد.");
    }

    @Override
    protected void onDestroy() {
        stopReading();
        if (tts != null) {
            tts.shutdown();
        }
        super.onDestroy();
    }
}
