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

public class MainActivity extends Activity implements TextToSpeech.OnInitListener {

    private TextToSpeech tts;
    private EditText inputText;
    private TextView statusText;
    private boolean isReady = false;
    private boolean isStopped = false;
    private Voice bestEnVoice = null;
    private Voice bestFaVoice = null;

    private final List<String[]> vocabQueue = new ArrayList<>();
    private int currentIndex = 0;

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
        btnPlay.setText("▶ خواندن طبیعی دوزبانه (آفلاین)");
        btnPlay.setOnClickListener(v -> startReading());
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
            selectBestOfflineVoices();
            tts.setSpeechRate(0.92f);
            tts.setPitch(0.98f);

            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String utteranceId) {}

                @Override
                public void onDone(String utteranceId) {
                    if (!isStopped && utteranceId.startsWith("NEXT_")) {
                        runOnUiThread(() -> {
                            currentIndex++;
                            speakNextItem();
                        });
                    }
                }

                @Override
                public void onError(String utteranceId) {}
            });

            isReady = true;
            statusText.setText("آماده | انگلیسی: " + (bestEnVoice != null ? "آفلاین بهینه" : "پیش‌فرض")
                    + " | فارسی: " + (bestFaVoice != null ? "آفلاین بهینه" : "پیش‌فرض"));
        } else {
            statusText.setText("خطا در راه‌اندازی موتور TTS اندروید.");
        }
    }

    private void selectBestOfflineVoices() {
        try {
            Set<Voice> voices = tts.getVoices();
            if (voices == null) return;

            int enScore = -1;
            int faScore = -1;

            for (Voice v : voices) {
                if (v.isNetworkConnectionRequired()) continue;

                String lang = v.getLocale().getLanguage();
                int quality = v.getQuality();

                if ("en".equals(lang) && "US".equals(v.getLocale().getCountry())) {
                    if (quality > enScore) {
                        enScore = quality;
                        bestEnVoice = v;
                    }
                } else if ("fa".equals(lang)) {
                    if (quality > faScore) {
                        faScore = quality;
                        bestFaVoice = v;
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void startReading() {
        if (!isReady) {
            Toast.makeText(this, "موتور صوتی هنوز آماده نیست.", Toast.LENGTH_SHORT).show();
            return;
        }
        String raw = inputText.getText().toString().trim();
        if (raw.isEmpty()) return;

        vocabQueue.clear();
        String[] lines = raw.split("\n");
        for (String line : lines) {
            String clean = line.trim();
            if (clean.isEmpty()) continue;
            if (clean.equalsIgnoreCase("English | معنی") || clean.startsWith("گروه ")) {
                continue;
            }
            if (clean.contains("|")) {
                String[] parts = clean.split("\\|", 2);
                vocabQueue.add(new String[]{parts[0].trim(), parts[1].trim().replace("؛", "، ")});
            } else {
                vocabQueue.add(new String[]{clean, ""});
            }
        }

        if (vocabQueue.isEmpty()) return;

        isStopped = false;
        currentIndex = 0;
        statusText.setText("در حال خواندن (" + vocabQueue.size() + " مورد)...");
        speakNextItem();
    }

    private void speakNextItem() {
        if (isStopped || currentIndex >= vocabQueue.size()) {
            statusText.setText("خواندن کامل شد.");
            return;
        }

        String[] pair = vocabQueue.get(currentIndex);
        String en = pair[0];
        String fa = pair[1];

        if (bestEnVoice != null) {
            tts.setVoice(bestEnVoice);
        } else {
            tts.setLanguage(Locale.US);
        }
        HashMap<String, String> pEn = new HashMap<>();
        pEn.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "EN_" + currentIndex);
        tts.speak(en, TextToSpeech.QUEUE_ADD, pEn);

        tts.playSilentUtterance(450, TextToSpeech.QUEUE_ADD, "PAUSE1_" + currentIndex);

        if (!fa.isEmpty()) {
            if (bestFaVoice != null) {
                tts.setVoice(bestFaVoice);
            } else {
                tts.setLanguage(new Locale("fa", "IR"));
            }
            HashMap<String, String> pFa = new HashMap<>();
            pFa.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "NEXT_" + currentIndex);
            tts.speak(fa, TextToSpeech.QUEUE_ADD, pFa);

            tts.playSilentUtterance(800, TextToSpeech.QUEUE_ADD, "PAUSE2_" + currentIndex);
        } else {
            currentIndex++;
            speakNextItem();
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

            if (bestFaVoice != null) {
                tts.setVoice(bestFaVoice);
            } else {
                tts.setLanguage(new Locale("fa", "IR"));
            }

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
        if (tts != null) tts.stop();
        statusText.setText("متوقف شد.");
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
