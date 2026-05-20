/*
 * Copyright(c) Live2D Inc. All rights reserved.
 *
 * Use of this source code is governed by the Live2D Open Software license
 * that can be found at http://live2d.com/eula/live2d-open-software-license-agreement_en.html.
 */

package com.live2d.demo.full;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String TAG = "Live2DGuide";

    // 改成你当前小后端电脑的真实 IPv4 地址
    private static final String GUIDE_CHAT_URL = "http://172.16.172.131:8080/api/guide/chat";
    private static final String GUIDE_VOICE_CHAT_URL = "http://172.16.172.131:8080/api/guide/voice/chat";

    private static final int REQUEST_RECORD_AUDIO_PERMISSION = 2001;

    // 只作为兜底欢迎语 / audioUrl 为空时使用。正式回答优先播放后端 audioUrl。
    private static final boolean ENABLE_NATIVE_TTS = true;

    private GLSurfaceView glSurfaceView;
    private GLRenderer glRenderer;

    private TextView titleText;
    private TextView targetText;
    private TextView onlineText;
    private TextView guideStateText;
    private TextView lastQuestionText;
    private TextView answerText;
    private ScrollView answerScrollView;

    private EditText questionInput;

    private Button quickBtn1;
    private Button quickBtn2;
    private Button quickBtn3;
    private Button voiceMainButton;
    private Button sendButton;

    // 地图 / 路线状态卡片
    private TextView mapCardTitleText;
    private TextView mapCardStatusText;
    private TextView mapCardDescText;
    private TextView mapCardMetaText;
    private Button mapCardButton;
    private Button nearbyGuideButton;

    private TextToSpeech textToSpeech;
    private MediaPlayer mediaPlayer;
    private MediaRecorder mediaRecorder;

    private File currentAudioFile;

    private boolean ttsReady = false;
    private boolean requesting = false;
    private boolean hasPlayedWelcome = false;
    private boolean recording = false;
    private boolean voiceFlowActive = false;

    private long recordStartTime = 0L;

    private String pendingTtsText = "";

    private String sessionId = "";
    private String conversationId = "";

    // uni-app 登录会话ID，只用于记录来源，不再当作 AI 对话ID
    private String appAuthSessionId = "";

    // 来自 uni-app 的真实身份参数
    private String appUserId = "";
    private String loginUserId = "";
    private String visitorId = "";

    private String from = "";
    private String entry = "";
    private String scenicName = "";
    private String scenicId = "";

    private String contextType = "";
    private String contextName = "";
    private String autoQuestion = "";

    private String areaName = "";
    private String areaCode = "";
    private String spotName = "";
    private String spotId = "";

    // GPS / 现场导览扩展参数
    private String mode = "";
    private String trigger = "";
    private String distance = "";
    private String latitude = "";
    private String longitude = "";

    // 数字人形象 / 音色配置参数
    private String avatarId = "guide_default_01";
    private String avatarName = "默认导览员";

    private String clothesMode = "";
    private String voiceId = "zhitian_emo";
    private String voiceName = "亲和女声";
    private String welcomeText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        handleGuideIntent(getIntent());
        resetSession();
        initTtsIfNeeded();

        glSurfaceView = new GLSurfaceView(this);

        // 关键：防止录音权限弹窗 / Activity 短暂 pause 后 Live2D 黑屏
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.HONEYCOMB) {
            glSurfaceView.setPreserveEGLContextOnPause(true);
        }

        glSurfaceView.setEGLContextClientVersion(2);

        glRenderer = new GLRenderer();
        glSurfaceView.setRenderer(glRenderer);
        glSurfaceView.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);

        glSurfaceView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, final MotionEvent event) {
                final float pointX = event.getX();
                final float pointY = event.getY();

                glSurfaceView.queueEvent(new Runnable() {
                    @Override
                    public void run() {
                        switch (event.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                LAppDelegate.getInstance().onTouchBegan(pointX, pointY);
                                break;
                            case MotionEvent.ACTION_UP:
                                LAppDelegate.getInstance().onTouchEnd(pointX, pointY);
                                break;
                            case MotionEvent.ACTION_MOVE:
                                LAppDelegate.getInstance().onTouchMoved(pointX, pointY);
                                break;
                            default:
                                break;
                        }
                    }
                });

                return true;
            }
        });

        FrameLayout rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.rgb(238, 247, 255));

        rootLayout.addView(
                glSurfaceView,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                )
        );

        addTopStatusBar(rootLayout);
        addVoiceGuidePanel(rootLayout);

        setContentView(rootLayout);

        bindEvents();
        showWelcomeMessage();

        if (autoQuestion != null && autoQuestion.trim().length() > 0) {
            questionInput.setText(autoQuestion);
            askGuide(autoQuestion);
        }

        hideSystemBars();
    }

    private void addTopStatusBar(FrameLayout rootLayout) {
        LinearLayout topPanel = new LinearLayout(this);
        topPanel.setOrientation(LinearLayout.VERTICAL);
        topPanel.setPadding(dp(14), dp(8), dp(14), dp(8));
        topPanel.setBackground(createRoundBg(Color.argb(188, 255, 255, 255), dp(16)));

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);
        firstRow.setGravity(Gravity.CENTER_VERTICAL);

        titleText = new TextView(this);
        titleText.setText(getGuideTitleText());
        titleText.setTextColor(Color.rgb(18, 48, 78));
        titleText.setTextSize(16);
        titleText.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        onlineText = new TextView(this);
        onlineText.setText(getOnlineStatusText());
        onlineText.setTextColor(isOnsiteMode() ? Color.rgb(24, 179, 104) : Color.rgb(47, 128, 237));
        onlineText.setTextSize(12);
        onlineText.setGravity(Gravity.RIGHT);

        firstRow.addView(titleText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        firstRow.addView(onlineText, new LinearLayout.LayoutParams(dp(78), LinearLayout.LayoutParams.WRAP_CONTENT));

        targetText = new TextView(this);
        targetText.setText(getTopTargetText());
        targetText.setTextColor(Color.rgb(95, 116, 138));
        targetText.setTextSize(11);
        targetText.setPadding(0, dp(3), 0, 0);

        topPanel.addView(firstRow);
        topPanel.addView(targetText);

        FrameLayout.LayoutParams topParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        topParams.gravity = Gravity.TOP;
        topParams.leftMargin = dp(16);
        topParams.rightMargin = dp(16);
        topParams.topMargin = dp(12);

        rootLayout.addView(topPanel, topParams);
    }

    private void addVoiceGuidePanel(FrameLayout rootLayout) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(12));
        panel.setBackground(createRoundBg(Color.argb(232, 255, 255, 255), dp(24)));

        LinearLayout panelTitleRow = new LinearLayout(this);
        panelTitleRow.setOrientation(LinearLayout.HORIZONTAL);
        panelTitleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView guideTitle = new TextView(this);
        guideTitle.setText("我可以这样帮你");
        guideTitle.setTextColor(Color.rgb(24, 48, 72));
        guideTitle.setTextSize(15);
        guideTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        guideStateText = new TextView(this);
        guideStateText.setText("等待提问");
        guideStateText.setTextColor(Color.rgb(105, 128, 150));
        guideStateText.setTextSize(12);
        guideStateText.setGravity(Gravity.RIGHT);

        panelTitleRow.addView(guideTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        panelTitleRow.addView(guideStateText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        panel.addView(panelTitleRow);

        addGuideMapCard(panel);

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setPadding(0, dp(8), 0, dp(6));

        quickBtn1 = createQuickButton("介绍景区");
        quickBtn2 = createQuickButton("推荐路线");
        quickBtn3 = createQuickButton("特色亮点");

        LinearLayout.LayoutParams q1Params = new LinearLayout.LayoutParams(0, dp(34), 1);
        q1Params.rightMargin = dp(6);

        LinearLayout.LayoutParams q2Params = new LinearLayout.LayoutParams(0, dp(34), 1);
        q2Params.leftMargin = dp(3);
        q2Params.rightMargin = dp(3);

        LinearLayout.LayoutParams q3Params = new LinearLayout.LayoutParams(0, dp(34), 1);
        q3Params.leftMargin = dp(6);

        quickRow.addView(quickBtn1, q1Params);
        quickRow.addView(quickBtn2, q2Params);
        quickRow.addView(quickBtn3, q3Params);
        panel.addView(quickRow);

        lastQuestionText = new TextView(this);
        lastQuestionText.setText("长按说话，让数字人为你讲解");
        lastQuestionText.setTextColor(Color.rgb(98, 116, 138));
        lastQuestionText.setTextSize(12);
        lastQuestionText.setPadding(dp(2), 0, dp(2), dp(5));
        panel.addView(lastQuestionText);

        LinearLayout answerBox = new LinearLayout(this);
        answerBox.setOrientation(LinearLayout.VERTICAL);
        answerBox.setPadding(dp(12), dp(8), dp(12), dp(8));
        answerBox.setBackground(createStrokeRoundBg(
                Color.argb(210, 248, 251, 255),
                Color.argb(65, 47, 128, 237),
                dp(18)
        ));

        TextView answerLabel = new TextView(this);
        answerLabel.setText("讲解字幕");
        answerLabel.setTextColor(Color.rgb(47, 128, 237));
        answerLabel.setTextSize(12);
        answerLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        answerScrollView = new ScrollView(this);
        answerScrollView.setFillViewport(false);

        answerText = new TextView(this);
        answerText.setTextColor(Color.rgb(42, 60, 80));
        answerText.setTextSize(14);
        answerText.setLineSpacing(dp(4), 1.0f);
        answerText.setPadding(0, dp(5), 0, 0);

        answerScrollView.addView(
                answerText,
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT
                )
        );

        answerBox.addView(answerLabel);
        answerBox.addView(answerScrollView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)));
        panel.addView(answerBox);

        voiceMainButton = new Button(this);
        voiceMainButton.setText("🎙 长按说话");
        voiceMainButton.setTextSize(16);
        voiceMainButton.setTextColor(Color.WHITE);
        voiceMainButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        voiceMainButton.setAllCaps(false);
        voiceMainButton.setBackground(createRoundBg(Color.rgb(47, 128, 237), dp(25)));

        LinearLayout.LayoutParams voiceMainParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
        );
        voiceMainParams.topMargin = dp(9);
        panel.addView(voiceMainButton, voiceMainParams);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, dp(8), 0, 0);

        questionInput = new EditText(this);
        questionInput.setHint("也可以输入文字问题...");
        questionInput.setTextSize(14);
        questionInput.setSingleLine(true);
        questionInput.setPadding(dp(12), 0, dp(12), 0);
        questionInput.setBackground(createRoundBg(Color.rgb(245, 249, 255), dp(18)));

        sendButton = new Button(this);
        sendButton.setText("发送");
        sendButton.setTextSize(14);
        sendButton.setTextColor(Color.WHITE);
        sendButton.setAllCaps(false);
        sendButton.setBackground(createRoundBg(Color.rgb(35, 135, 230), dp(18)));

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(0, dp(40), 1);
        inputParams.rightMargin = dp(8);
        inputRow.addView(questionInput, inputParams);

        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(72), dp(40));
        inputRow.addView(sendButton, sendParams);
        panel.addView(inputRow);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        panelParams.gravity = Gravity.BOTTOM;
        panelParams.leftMargin = dp(14);
        panelParams.rightMargin = dp(14);
        panelParams.bottomMargin = dp(18);

        rootLayout.addView(panel, panelParams);
    }

    private void addGuideMapCard(LinearLayout panel) {
        LinearLayout mapCard = new LinearLayout(this);
        mapCard.setOrientation(LinearLayout.VERTICAL);
        mapCard.setPadding(dp(12), dp(8), dp(12), dp(8));
        mapCard.setBackground(createStrokeRoundBg(
                Color.argb(218, 240, 249, 255),
                Color.argb(80, 47, 128, 237),
                dp(18)
        ));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        mapCardTitleText = new TextView(this);
        mapCardTitleText.setText(getMapCardTitleText());
        mapCardTitleText.setTextColor(Color.rgb(24, 48, 72));
        mapCardTitleText.setTextSize(13);
        mapCardTitleText.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        mapCardStatusText = new TextView(this);
        mapCardStatusText.setText(getMapCardStatusText());
        mapCardStatusText.setTextColor(isOnsiteMode() ? Color.rgb(22, 163, 74) : Color.rgb(47, 128, 237));
        mapCardStatusText.setTextSize(11);
        mapCardStatusText.setGravity(Gravity.RIGHT);

        titleRow.addView(mapCardTitleText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        titleRow.addView(mapCardStatusText, new LinearLayout.LayoutParams(dp(92), LinearLayout.LayoutParams.WRAP_CONTENT));
        mapCard.addView(titleRow);

        mapCardDescText = new TextView(this);
        mapCardDescText.setText(getMapCardDescText());
        mapCardDescText.setTextColor(Color.rgb(65, 83, 105));
        mapCardDescText.setTextSize(12);
        mapCardDescText.setPadding(0, dp(4), 0, 0);
        mapCard.addView(mapCardDescText);

        mapCardMetaText = new TextView(this);
        mapCardMetaText.setText(getMapCardMetaText());
        mapCardMetaText.setTextColor(Color.rgb(112, 128, 145));
        mapCardMetaText.setTextSize(11);
        mapCardMetaText.setPadding(0, dp(3), 0, dp(6));
        mapCard.addView(mapCardMetaText);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);

        mapCardButton = createMiniActionButton("查看地图");
        nearbyGuideButton = createMiniActionButton("讲解附近");

        LinearLayout.LayoutParams leftParams = new LinearLayout.LayoutParams(0, dp(32), 1);
        leftParams.rightMargin = dp(6);
        actionRow.addView(mapCardButton, leftParams);

        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, dp(32), 1);
        rightParams.leftMargin = dp(6);
        actionRow.addView(nearbyGuideButton, rightParams);

        mapCard.addView(actionRow);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cardParams.topMargin = dp(8);
        cardParams.bottomMargin = dp(4);

        panel.addView(mapCard, cardParams);
    }

    private void bindEvents() {
        View.OnClickListener quickClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Button button = (Button) v;
                String question = button.getText().toString();
                questionInput.setText(question);
                askGuide(question);
            }
        };

        quickBtn1.setOnClickListener(quickClick);
        quickBtn2.setOnClickListener(quickClick);
        quickBtn3.setOnClickListener(quickClick);

        voiceMainButton.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startVoiceRecord();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        stopVoiceRecordAndUpload();
                        return true;
                    default:
                        return true;
                }
            }
        });

        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                String question = questionInput.getText().toString().trim();
                if (question.length() == 0) {
                    showToast("请先输入你想咨询的问题");
                    return;
                }
                askGuide(question);
            }
        });

        if (mapCardButton != null) {
            mapCardButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    handleMapCardClick();
                }
            });
        }

        if (nearbyGuideButton != null) {
            nearbyGuideButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    String question = buildNearbyGuideQuestion();
                    questionInput.setText(question);
                    askGuide(question);
                }
            });
        }
    }

    private void askGuide(final String rawQuestion) {
        final String question = rawQuestion == null ? "" : rawQuestion.trim();

        if (question.length() == 0) {
            showToast("请先输入你想咨询的问题");
            return;
        }

        if (requesting) {
            showToast("数字人正在处理，请稍候");
            return;
        }

        requesting = true;
        hideKeyboard();

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                guideStateText.setText("正在思考");
                voiceMainButton.setText("AI 正在思考...");
                questionInput.setText("");
                lastQuestionText.setText("游客提问：" + question);
                answerText.setText("正在结合当前导览对象生成讲解内容，请稍候...");
                scrollAnswerToTop();
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;

                try {
                    URL url = new URL(GUIDE_CHAT_URL);
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(8000);
                    connection.setReadTimeout(30000);
                    connection.setDoOutput(true);
                    connection.setDoInput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    connection.setRequestProperty("Accept", "application/json");

                    JSONObject requestJson = buildRequestJson(question);

                    OutputStream outputStream = connection.getOutputStream();
                    BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
                    writer.write(requestJson.toString());
                    writer.flush();
                    writer.close();
                    outputStream.close();

                    int responseCode = connection.getResponseCode();
                    InputStream inputStream = responseCode >= 200 && responseCode < 300 ? connection.getInputStream() : connection.getErrorStream();
                    String responseText = readStream(inputStream);

                    if (responseCode >= 200 && responseCode < 300) {
                        final GuideResponse guideResponse = parseGuideResponse(responseText);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                requesting = false;
                                voiceFlowActive = false;
                                guideStateText.setText("讲解完成");
                                voiceMainButton.setText("🎙 长按说话");

                                if (guideResponse.questionText != null && guideResponse.questionText.trim().length() > 0) {
                                    lastQuestionText.setText("游客提问：" + guideResponse.questionText);
                                }

                                showGuideAnswer(guideResponse.answer);
                                updateQuickButtons(guideResponse.suggestions);

                                if (guideResponse.conversationId != null && guideResponse.conversationId.trim().length() > 0) {
                                    conversationId = guideResponse.conversationId.trim();
                                }

                                playAnswerVoice(guideResponse);
                            }
                        });
                    } else {
                        final String errorText = "请求失败，状态码：" + responseCode + "\n" + responseText;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                requesting = false;
                                voiceFlowActive = false;
                                guideStateText.setText("请求失败");
                                voiceMainButton.setText("🎙 长按说话");
                                showGuideAnswer(errorText);
                            }
                        });
                    }

                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            requesting = false;
                            voiceFlowActive = false;
                            guideStateText.setText("连接异常");
                            voiceMainButton.setText("🎙 长按说话");
                            showGuideAnswer("暂时无法连接后端服务。\n\n请检查：\n1. 小后端是否正在运行\n2. 手机和电脑是否在同一个局域网\n3. GUIDE_CHAT_URL 是否是当前电脑 IPv4 地址\n4. AndroidManifest 是否允许 HTTP 网络请求");
                        }
                    });
                    Log.e(TAG, "文本问答失败", e);
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }
        }).start();
    }

    private JSONObject buildRequestJson(String question) throws Exception {
        JSONObject requestJson = new JSONObject();

        String realUserId = getEffectiveNativeUserId();
        String realSessionId = firstNotEmpty(sessionId, conversationId);
        String realConversationId = firstNotEmpty(conversationId, sessionId);

        requestJson.put("sessionId", safeString(realSessionId));
        requestJson.put("session_id", safeString(realSessionId));

        // APP 登录会话ID单独传，避免污染 AI 对话ID
        requestJson.put("authSessionId", safeString(appAuthSessionId));
        requestJson.put("auth_session_id", safeString(appAuthSessionId));
        requestJson.put("app_session_id", safeString(appAuthSessionId));

        requestJson.put("userId", safeString(realUserId));
        requestJson.put("user_id", safeString(realUserId));

        requestJson.put("loginUserId", safeString(loginUserId));
        requestJson.put("login_user_id", safeString(loginUserId));

        requestJson.put("visitorId", safeString(visitorId));
        requestJson.put("visitor_id", safeString(visitorId));

        if (realConversationId != null && realConversationId.trim().length() > 0) {
            requestJson.put("conversationId", realConversationId);
            requestJson.put("conversation_id", realConversationId);
        }

        requestJson.put("question", question);
        requestJson.put("scenicName", getTargetName());
        requestJson.put("scenic_name", getTargetName());
        requestJson.put("needVoice", true);
        requestJson.put("need_voice", true);
        requestJson.put("enableTts", true);
        requestJson.put("enable_tts", true);
        requestJson.put("voice", safeString(getEffectiveVoiceId()));
        requestJson.put("voiceId", safeString(getEffectiveVoiceId()));
        requestJson.put("voice_id", safeString(getEffectiveVoiceId()));

        requestJson.put("avatarId", safeString(avatarId));
        requestJson.put("avatar_id", safeString(avatarId));
        requestJson.put("avatarName", safeString(avatarName));
        requestJson.put("avatar_name", safeString(avatarName));
        requestJson.put("clothesMode", safeString(clothesMode));
        requestJson.put("clothes_mode", safeString(clothesMode));
        requestJson.put("inputType", "text");
        requestJson.put("input_type", "text");
        requestJson.put("enableContext", true);
        requestJson.put("enable_context", true);
        requestJson.put("scenicId", safeString(scenicId));
        requestJson.put("contextType", safeString(contextType));
        requestJson.put("contextName", safeString(contextName));
        requestJson.put("entry", safeString(entry));

        requestJson.put("areaCode", safeString(areaCode));
        requestJson.put("area_code", safeString(areaCode));
        requestJson.put("areaName", safeString(areaName));
        requestJson.put("area_name", safeString(areaName));

        String sceneCode = firstNotEmpty(spotId, scenicId);
        String sceneName = firstNotEmpty(spotName, scenicName);

        requestJson.put("sceneCode", safeString(sceneCode));
        requestJson.put("scene_code", safeString(sceneCode));
        requestJson.put("sceneName", safeString(sceneName));
        requestJson.put("scene_name", safeString(sceneName));

        requestJson.put("currentSpotId", safeString(spotId));
        requestJson.put("current_spot_id", safeString(spotId));
        requestJson.put("currentSpotName", safeString(spotName));
        requestJson.put("current_spot_name", safeString(spotName));

        // GPS / 现场导览扩展信息，后端暂时不用也不会影响
        requestJson.put("mode", safeString(mode));
        requestJson.put("trigger", safeString(trigger));
        requestJson.put("distance", safeString(distance));
        requestJson.put("latitude", safeString(latitude));
        requestJson.put("longitude", safeString(longitude));

        Log.d(TAG, "文本问答真实身份参数 realUserId=" + realUserId
                + ", appUserId=" + appUserId
                + ", loginUserId=" + loginUserId
                + ", visitorId=" + visitorId
                + ", appAuthSessionId=" + appAuthSessionId
                + ", sessionId=" + realSessionId
                + ", conversationId=" + realConversationId);

        return requestJson;
    }

    private void startVoiceRecord() {
        voiceFlowActive = true;

        if (requesting) {
            voiceFlowActive = false;
            showToast("数字人正在处理，请稍候");
            return;
        }

        if (recording) {
            return;
        }

        if (!hasRecordPermission()) {
            requestRecordPermission();
            return;
        }

        try {
            stopCurrentAudio();
            hideKeyboard();

            File dir = new File(getCacheDir(), "voice");
            if (!dir.exists()) {
                boolean ignored = dir.mkdirs();
            }

            currentAudioFile = new File(dir, "guide_voice_" + System.currentTimeMillis() + ".m4a");

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setAudioSamplingRate(16000);
            mediaRecorder.setAudioEncodingBitRate(64000);
            mediaRecorder.setOutputFile(currentAudioFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();

            recording = true;
            recordStartTime = System.currentTimeMillis();

            guideStateText.setText("正在聆听");
            voiceMainButton.setText("松开发送");
            lastQuestionText.setText("正在录音，请说出你的问题");
            answerText.setText("我正在聆听你的语音问题...");
            scrollAnswerToTop();

            if (glSurfaceView != null) {
                glSurfaceView.requestRender();
            }

        } catch (Exception e) {
            voiceFlowActive = false;
            recording = false;
            recordStartTime = 0L;
            releaseRecorder();
            guideStateText.setText("录音失败");
            voiceMainButton.setText("🎙 长按说话");
            showToast("录音启动失败");
            Log.e(TAG, "录音启动失败", e);
        }
    }

    private void stopVoiceRecordAndUpload() {
        if (!recording) {
            return;
        }

        recording = false;
        long duration = System.currentTimeMillis() - recordStartTime;
        recordStartTime = 0L;

        try {
            if (mediaRecorder != null) {
                mediaRecorder.stop();
            }
        } catch (Exception e) {
            Log.e(TAG, "录音停止异常", e);
        } finally {
            releaseRecorder();
        }

        if (duration < 600) {
            voiceFlowActive = false;
            guideStateText.setText("等待提问");
            voiceMainButton.setText("🎙 长按说话");
            lastQuestionText.setText("录音时间太短，请重新长按说话");
            answerText.setText("请长按按钮说出完整问题，松开后我会为你识别并讲解。");
            if (currentAudioFile != null && currentAudioFile.exists()) {
                boolean ignored = currentAudioFile.delete();
            }
            if (glSurfaceView != null) {
                glSurfaceView.requestRender();
            }
            return;
        }

        if (currentAudioFile == null || !currentAudioFile.exists()) {
            voiceFlowActive = false;
            guideStateText.setText("录音失败");
            voiceMainButton.setText("🎙 长按说话");
            showToast("没有获取到录音文件");
            return;
        }

        uploadVoiceToGuide(currentAudioFile);
    }

    private void releaseRecorder() {
        try {
            if (mediaRecorder != null) {
                mediaRecorder.reset();
                mediaRecorder.release();
                mediaRecorder = null;
            }
        } catch (Exception ignored) {
            mediaRecorder = null;
        }
    }

    private boolean hasRecordPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return true;
        }
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestRecordPermission() {
        voiceFlowActive = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO_PERMISSION);
        } else {
            voiceFlowActive = false;
        }
    }

    private void uploadVoiceToGuide(final File audioFile) {
        if (audioFile == null || !audioFile.exists()) {
            voiceFlowActive = false;
            showToast("录音文件不存在");
            return;
        }

        requesting = true;
        voiceFlowActive = true;

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                guideStateText.setText("正在识别");
                voiceMainButton.setText("正在识别语音...");
                lastQuestionText.setText("正在识别你的语音问题");
                answerText.setText("正在进行语音识别并生成讲解内容，请稍候...");
                scrollAnswerToTop();
                if (glSurfaceView != null) {
                    glSurfaceView.requestRender();
                }
            }
        });

        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;

                try {
                    String boundary = "----Live2DGuideBoundary" + System.currentTimeMillis();
                    URL url = new URL(GUIDE_VOICE_CHAT_URL);
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(60000);
                    connection.setDoOutput(true);
                    connection.setDoInput(true);
                    connection.setUseCaches(false);
                    connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                    connection.setRequestProperty("Accept", "application/json");

                    DataOutputStream outputStream = new DataOutputStream(connection.getOutputStream());

                    String realUserId = getEffectiveNativeUserId();
                    String realSessionId = firstNotEmpty(sessionId, conversationId);
                    String realConversationId = firstNotEmpty(conversationId, sessionId);

                    writeFormField(outputStream, boundary, "sessionId", realSessionId);
                    writeFormField(outputStream, boundary, "session_id", realSessionId);

                    // APP 登录会话ID单独传，避免污染 AI 对话ID
                    writeFormField(outputStream, boundary, "authSessionId", safeString(appAuthSessionId));
                    writeFormField(outputStream, boundary, "auth_session_id", safeString(appAuthSessionId));
                    writeFormField(outputStream, boundary, "app_session_id", safeString(appAuthSessionId));

                    writeFormField(outputStream, boundary, "userId", realUserId);
                    writeFormField(outputStream, boundary, "user_id", realUserId);

                    writeFormField(outputStream, boundary, "loginUserId", loginUserId);
                    writeFormField(outputStream, boundary, "login_user_id", loginUserId);

                    writeFormField(outputStream, boundary, "visitorId", visitorId);
                    writeFormField(outputStream, boundary, "visitor_id", visitorId);

                    if (realConversationId != null && realConversationId.trim().length() > 0) {
                        writeFormField(outputStream, boundary, "conversationId", realConversationId);
                        writeFormField(outputStream, boundary, "conversation_id", realConversationId);
                    }

                    writeFormField(outputStream, boundary, "scenicName", getTargetName());
                    writeFormField(outputStream, boundary, "scenic_name", getTargetName());
                    writeFormField(outputStream, boundary, "areaCode", safeString(areaCode));
                    writeFormField(outputStream, boundary, "area_code", safeString(areaCode));
                    writeFormField(outputStream, boundary, "areaName", safeString(areaName));
                    writeFormField(outputStream, boundary, "area_name", safeString(areaName));

                    String sceneCode = firstNotEmpty(spotId, scenicId);
                    String sceneName = firstNotEmpty(spotName, scenicName);

                    writeFormField(outputStream, boundary, "sceneCode", safeString(sceneCode));
                    writeFormField(outputStream, boundary, "scene_code", safeString(sceneCode));
                    writeFormField(outputStream, boundary, "sceneName", safeString(sceneName));
                    writeFormField(outputStream, boundary, "scene_name", safeString(sceneName));

                    writeFormField(outputStream, boundary, "currentSpotId", safeString(spotId));
                    writeFormField(outputStream, boundary, "current_spot_id", safeString(spotId));
                    writeFormField(outputStream, boundary, "currentSpotName", safeString(spotName));
                    writeFormField(outputStream, boundary, "current_spot_name", safeString(spotName));

                    writeFormField(outputStream, boundary, "voice", getEffectiveVoiceId());
                    writeFormField(outputStream, boundary, "voiceId", getEffectiveVoiceId());
                    writeFormField(outputStream, boundary, "voice_id", getEffectiveVoiceId());

                    writeFormField(outputStream, boundary, "avatarId", safeString(avatarId));
                    writeFormField(outputStream, boundary, "avatar_id", safeString(avatarId));
                    writeFormField(outputStream, boundary, "avatarName", safeString(avatarName));
                    writeFormField(outputStream, boundary, "avatar_name", safeString(avatarName));
                    writeFormField(outputStream, boundary, "clothesMode", safeString(clothesMode));
                    writeFormField(outputStream, boundary, "clothes_mode", safeString(clothesMode));
                    writeFormField(outputStream, boundary, "enableContext", "true");
                    writeFormField(outputStream, boundary, "enable_context", "true");
                    writeFormField(outputStream, boundary, "needVoice", "true");
                    writeFormField(outputStream, boundary, "need_voice", "true");
                    writeFormField(outputStream, boundary, "enableTts", "true");
                    writeFormField(outputStream, boundary, "enable_tts", "true");
                    writeFormField(outputStream, boundary, "inputType", "voice");
                    writeFormField(outputStream, boundary, "input_type", "voice");

                    writeFormField(outputStream, boundary, "mode", safeString(mode));
                    writeFormField(outputStream, boundary, "trigger", safeString(trigger));
                    writeFormField(outputStream, boundary, "distance", safeString(distance));
                    writeFormField(outputStream, boundary, "latitude", safeString(latitude));
                    writeFormField(outputStream, boundary, "longitude", safeString(longitude));

                    Log.d(TAG, "语音问答真实身份参数 realUserId=" + realUserId
                            + ", appUserId=" + appUserId
                            + ", loginUserId=" + loginUserId
                            + ", visitorId=" + visitorId
                            + ", appAuthSessionId=" + appAuthSessionId
                            + ", sessionId=" + realSessionId
                            + ", conversationId=" + realConversationId);

                    writeFileField(outputStream, boundary, "audio", audioFile, "audio/mp4");
                    outputStream.writeBytes("--" + boundary + "--\r\n");
                    outputStream.flush();
                    outputStream.close();

                    int responseCode = connection.getResponseCode();
                    InputStream inputStream = responseCode >= 200 && responseCode < 300 ? connection.getInputStream() : connection.getErrorStream();
                    String responseText = readStream(inputStream);

                    if (responseCode >= 200 && responseCode < 300) {
                        final GuideResponse guideResponse = parseGuideResponse(responseText);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                requesting = false;
                                voiceFlowActive = false;
                                guideStateText.setText("识别完成");
                                voiceMainButton.setText("🎙 长按说话");

                                if (guideResponse.questionText != null
                                        && guideResponse.questionText.trim().length() > 0
                                        && !"null".equalsIgnoreCase(guideResponse.questionText.trim())) {
                                    lastQuestionText.setText("游客提问：" + guideResponse.questionText);
                                } else {
                                    lastQuestionText.setText("语音提问已识别");
                                }

                                showGuideAnswer(guideResponse.answer);
                                updateQuickButtons(guideResponse.suggestions);

                                if (guideResponse.conversationId != null && guideResponse.conversationId.trim().length() > 0) {
                                    conversationId = guideResponse.conversationId.trim();
                                }

                                playAnswerVoice(guideResponse);
                                forceRenderLive2D();
                            }
                        });
                    } else {
                        final String errorText = "语音请求失败，状态码：" + responseCode + "\n" + responseText;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                requesting = false;
                                voiceFlowActive = false;
                                guideStateText.setText("识别失败");
                                voiceMainButton.setText("🎙 长按说话");
                                showGuideAnswer(errorText);
                                forceRenderLive2D();
                            }
                        });
                    }

                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            requesting = false;
                            voiceFlowActive = false;
                            guideStateText.setText("语音异常");
                            voiceMainButton.setText("🎙 长按说话");
                            showGuideAnswer("语音识别请求失败。\n\n请检查：\n1. 小后端语音接口是否启动\n2. GUIDE_VOICE_CHAT_URL 是否正确\n3. 后端是否能接收 multipart/form-data\n4. AI 端阿里云语音识别是否正常\n5. AI 端是否支持 m4a / audio/mp4 格式");
                            forceRenderLive2D();
                        }
                    });
                    Log.e(TAG, "上传语音失败", e);
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                    try {
                        if (audioFile.exists()) {
                            boolean ignored = audioFile.delete();
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }

    private void writeFormField(DataOutputStream outputStream, String boundary, String name, String value) throws Exception {
        if (value == null) {
            value = "";
        }
        outputStream.writeBytes("--" + boundary + "\r\n");
        outputStream.writeBytes("Content-Disposition: form-data; name=\"" + name + "\"\r\n");
        outputStream.writeBytes("Content-Type: text/plain; charset=UTF-8\r\n");
        outputStream.writeBytes("\r\n");
        outputStream.write(value.getBytes(StandardCharsets.UTF_8));
        outputStream.writeBytes("\r\n");
    }

    private void writeFileField(DataOutputStream outputStream, String boundary, String fieldName, File file, String mimeType) throws Exception {
        outputStream.writeBytes("--" + boundary + "\r\n");
        outputStream.writeBytes("Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + file.getName() + "\"\r\n");
        outputStream.writeBytes("Content-Type: " + mimeType + "\r\n");
        outputStream.writeBytes("\r\n");

        FileInputStream fileInputStream = new FileInputStream(file);
        byte[] buffer = new byte[4096];
        int length;
        while ((length = fileInputStream.read(buffer)) != -1) {
            outputStream.write(buffer, 0, length);
        }
        fileInputStream.close();
        outputStream.writeBytes("\r\n");
    }

    private GuideResponse parseGuideResponse(String responseText) {
        GuideResponse result = new GuideResponse();

        try {
            JSONObject root = new JSONObject(responseText);
            JSONObject data = null;
            if (root.has("data") && !root.isNull("data")) {
                Object dataObj = root.get("data");
                if (dataObj instanceof JSONObject) {
                    data = (JSONObject) dataObj;
                }
            }

            JSONObject source = data != null ? data : root;
            result.questionText = source.optString("questionText", "");
            if (result.questionText == null || result.questionText.trim().length() == 0) {
                result.questionText = source.optString("question_text", "");
            }
            if (result.questionText == null || result.questionText.trim().length() == 0) {
                result.questionText = source.optString("question", "");
            }
            if ("null".equalsIgnoreCase(result.questionText == null ? "" : result.questionText.trim())) {
                result.questionText = "";
            }

            result.answer = source.optString("answer", "");
            if (result.answer == null || result.answer.trim().length() == 0) {
                result.answer = source.optString("content", "");
            }

            result.audioUrl = source.optString("audioUrl", "");
            if (result.audioUrl == null || result.audioUrl.trim().length() == 0) {
                result.audioUrl = source.optString("audio_url", "");
            }

            result.conversationId = source.optString("conversationId", "");
            if (result.conversationId == null || result.conversationId.trim().length() == 0) {
                result.conversationId = source.optString("conversation_id", "");
            }

            result.messageId = source.optString("messageId", "");
            if (result.messageId == null || result.messageId.trim().length() == 0) {
                result.messageId = source.optString("message_id", "");
            }

            result.ttsError = source.optString("ttsError", "");
            if (result.ttsError == null || result.ttsError.trim().length() == 0) {
                result.ttsError = source.optString("tts_error", "");
            }

            JSONArray suggestionsArray = source.optJSONArray("suggestions");
            if (suggestionsArray != null) {
                for (int i = 0; i < suggestionsArray.length(); i++) {
                    String item = suggestionsArray.optString(i, "");
                    if (item != null && item.trim().length() > 0) {
                        result.suggestions.add(item.trim());
                    }
                }
            }

            JSONArray mouthFramesArray = source.optJSONArray("mouthFrames");
            if (mouthFramesArray == null) {
                mouthFramesArray = source.optJSONArray("mouth_frames");
            }
            if (mouthFramesArray != null) {
                for (int i = 0; i < mouthFramesArray.length(); i++) {
                    JSONObject frame = mouthFramesArray.optJSONObject(i);
                    if (frame == null) continue;
                    int t = frame.optInt("t", frame.optInt("time", 0));
                    double openValue = frame.optDouble("open", frame.optDouble("mouthOpen", 0.0));
                    double formValue = frame.optDouble("form", frame.optDouble("mouthForm", 0.0));
                    result.mouthFrames.add(new MouthSyncManager.MouthFrame(t, (float) openValue, (float) formValue));
                }
            }

            Log.d(TAG, "解析到 questionText: " + result.questionText);
            Log.d(TAG, "解析到 audioUrl: " + result.audioUrl);
            Log.d(TAG, "解析到 mouthFrames 数量: " + result.mouthFrames.size());

            if (result.answer == null || result.answer.trim().length() == 0) {
                if (root.has("message")) {
                    result.answer = root.optString("message", "后端已返回，但 answer 为空。");
                } else {
                    result.answer = responseText;
                }
            }

            return result;
        } catch (Exception e) {
            result.answer = responseText;
            return result;
        }
    }

    private void showGuideAnswer(String answer) {
        String content = answer == null || answer.trim().length() == 0 ? "暂无讲解内容" : answer.trim();
        answerText.setText(content);
        scrollAnswerToTop();
    }

    private void updateQuickButtons(List<String> suggestions) {
        if (suggestions == null || suggestions.size() == 0) {
            return;
        }
        if (suggestions.size() > 0) quickBtn1.setText(suggestions.get(0));
        if (suggestions.size() > 1) quickBtn2.setText(suggestions.get(1));
        if (suggestions.size() > 2) quickBtn3.setText(suggestions.get(2));
    }

    private void showWelcomeMessage() {
        if (guideStateText != null) guideStateText.setText("等待提问");
        if (voiceMainButton != null) voiceMainButton.setText("🎙 长按说话");
        if (lastQuestionText != null) lastQuestionText.setText("长按说话，让数字人为你讲解");

        String visualText;

        if (isOnsiteMode()) {
            visualText = "已进入" + getTargetName() + "现场导览模式。\n\n我会以现场导游的身份为你讲解景区内容，也可以为你推荐路线、介绍附近景点。";
        } else {
            visualText = "您好，我是你的 AI 景区导览助手。\n\n你可以长按下方语音按钮直接提问，也可以选择快捷问题开始导览。";
        }

        if (answerText != null) {
            answerText.setText(visualText);
            scrollAnswerToTop();
        }

        // 如果有 autoQuestion，后面会自动请求后端 TTS，这里不再播放原生欢迎语，避免两个声音叠在一起
        if (autoQuestion == null || autoQuestion.trim().length() == 0) {
            playWelcomeVoiceOnce();
        }
    }

    private void playWelcomeVoiceOnce() {
        if (hasPlayedWelcome) return;
        hasPlayedWelcome = true;

        String target = getTargetName();

        if (welcomeText != null && welcomeText.trim().length() > 0) {
            speakText(welcomeText.trim());
            return;
        }

        String welcomeText;

        if (isOnsiteMode()) {
            welcomeText = "欢迎来到" + target + "，我是你的AI数字人现场导游。";
        } else if ("park".equals(contextType)) {
            welcomeText = "您好，我是您的AI景区导览助手。现在将为您讲解" + target + "。";
        } else if ("scenic".equals(contextType)) {
            welcomeText = "您好，我是您的AI景点讲解员。现在将为您介绍" + target + "。";
        } else {
            welcomeText = "您好，我是您的AI数字人导览助手。您可以通过语音向我提问。";
        }

        speakText(welcomeText);
    }

    private void handleGuideIntent(Intent intent) {
        if (intent == null) return;

        from = getSafeExtra(intent, "from");
        entry = getSafeExtra(intent, "entry");

        appUserId = firstNotEmpty(
                getSafeExtra(intent, "user_id"),
                getSafeExtra(intent, "userId")
        );

        loginUserId = firstNotEmpty(
                getSafeExtra(intent, "login_user_id"),
                getSafeExtra(intent, "loginUserId")
        );

        visitorId = firstNotEmpty(
                getSafeExtra(intent, "visitor_id"),
                getSafeExtra(intent, "visitorId")
        );

        String intentSessionId = firstNotEmpty(
                getSafeExtra(intent, "session_id"),
                getSafeExtra(intent, "sessionId")
        );

        // 注意：uni-app 传来的 session_id 是 APP 登录会话，不再直接当作 AI 对话 sessionId
        if (intentSessionId.length() > 0) {
            appAuthSessionId = intentSessionId;
        }

        String intentConversationId = firstNotEmpty(
                getSafeExtra(intent, "guide_conversation_id"),
                getSafeExtra(intent, "guideConversationId"),
                getSafeExtra(intent, "conversation_id"),
                getSafeExtra(intent, "conversationId")
        );

        // 只有明确是 AI 对话ID时才沿用；APP 登录 session_ / visitor_ 不用于 AI 对话
        if (isUsableGuideConversationId(intentConversationId)) {
            conversationId = intentConversationId;
        } else {
            conversationId = "";
        }

        // 每次从 uni-app 打开数字人，AI 对话 sessionId 重新生成
        sessionId = "";

        scenicName = firstNotEmpty(
                getSafeExtra(intent, "scenicName"),
                getSafeExtra(intent, "scene_name"),
                getSafeExtra(intent, "sceneName")
        );

        scenicId = firstNotEmpty(
                getSafeExtra(intent, "scenicId"),
                getSafeExtra(intent, "scene_code"),
                getSafeExtra(intent, "sceneCode")
        );

        contextType = getSafeExtra(intent, "contextType");
        contextName = getSafeExtra(intent, "contextName");
        autoQuestion = getSafeExtra(intent, "autoQuestion");

        areaName = firstNotEmpty(
                getSafeExtra(intent, "areaName"),
                getSafeExtra(intent, "area_name")
        );

        areaCode = firstNotEmpty(
                getSafeExtra(intent, "areaCode"),
                getSafeExtra(intent, "area_code")
        );

        spotName = firstNotEmpty(
                getSafeExtra(intent, "spotName"),
                getSafeExtra(intent, "current_spot_name"),
                getSafeExtra(intent, "currentSpotName")
        );

        spotId = firstNotEmpty(
                getSafeExtra(intent, "spotId"),
                getSafeExtra(intent, "current_spot_id"),
                getSafeExtra(intent, "currentSpotId")
        );

        mode = getSafeExtra(intent, "mode");
        trigger = getSafeExtra(intent, "trigger");
        distance = getSafeExtra(intent, "distance");
        latitude = getSafeExtra(intent, "latitude");
        longitude = getSafeExtra(intent, "longitude");

        avatarId = firstNotEmpty(
                getSafeExtra(intent, "avatarId"),
                getSafeExtra(intent, "avatar_id"),
                "guide_default_01"
        );

        avatarName = firstNotEmpty(
                getSafeExtra(intent, "avatarName"),
                getSafeExtra(intent, "avatar_name"),
                "默认导览员"
        );

        clothesMode = firstNotEmpty(
                getSafeExtra(intent, "clothesMode"),
                getSafeExtra(intent, "clothes_mode"),
                getSafeExtra(intent, "avatarClothesMode"),
                getSafeExtra(intent, "avatar_clothes_mode")
        );

        voiceId = firstNotEmpty(
                getSafeExtra(intent, "voiceId"),
                getSafeExtra(intent, "voice_id"),
                "zhitian_emo"
        );

        voiceName = firstNotEmpty(
                getSafeExtra(intent, "voiceName"),
                getSafeExtra(intent, "voice_name"),
                "亲和女声"
        );

        welcomeText = firstNotEmpty(
                getSafeExtra(intent, "welcomeText"),
                getSafeExtra(intent, "welcome_text")
        );

        Log.d(TAG, "from = " + from);
        Log.d(TAG, "entry = " + entry);
        Log.d(TAG, "appUserId = " + appUserId);
        Log.d(TAG, "loginUserId = " + loginUserId);
        Log.d(TAG, "visitorId = " + visitorId);
        Log.d(TAG, "appAuthSessionId = " + appAuthSessionId);
        Log.d(TAG, "sessionId = " + sessionId);
        Log.d(TAG, "conversationId = " + conversationId);
        Log.d(TAG, "scenicName = " + scenicName);
        Log.d(TAG, "scenicId = " + scenicId);
        Log.d(TAG, "contextType = " + contextType);
        Log.d(TAG, "contextName = " + contextName);
        Log.d(TAG, "autoQuestion = " + autoQuestion);
        Log.d(TAG, "areaName = " + areaName);
        Log.d(TAG, "areaCode = " + areaCode);
        Log.d(TAG, "spotName = " + spotName);
        Log.d(TAG, "spotId = " + spotId);
        Log.d(TAG, "mode = " + mode);
        Log.d(TAG, "trigger = " + trigger);
        Log.d(TAG, "distance = " + distance);
        Log.d(TAG, "latitude = " + latitude);
        Log.d(TAG, "longitude = " + longitude);
        Log.d(TAG, "action = " + intent.getAction());
        Log.d(TAG, "avatarId = " + avatarId);
        Log.d(TAG, "avatarName = " + avatarName);
        Log.d(TAG, "voiceId = " + voiceId);
        Log.d(TAG, "voiceName = " + voiceName);
        Log.d(TAG, "welcomeText = " + welcomeText);
        Log.d(TAG, "clothesMode = " + clothesMode);
    }

    private String getSafeExtra(Intent intent, String key) {
        String value = intent.getStringExtra(key);
        return value == null ? "" : value;
    }

    private String firstNotEmpty(String... values) {
        if (values == null) {
            return "";
        }

        for (String value : values) {
            if (value != null && value.trim().length() > 0) {
                return value.trim();
            }
        }

        return "";
    }

    private String getEffectiveVoiceId() {
        return firstNotEmpty(voiceId, "zhitian_emo");
    }

    private boolean isUsableGuideConversationId(String value) {
        if (value == null || value.trim().length() == 0) {
            return false;
        }

        String id = value.trim();

        // APP 登录会话 / 游客ID / 用户ID 都不能当 AI 对话ID
        if (id.startsWith("session_")
                || id.startsWith("visitor_")
                || id.startsWith("tourist_")
                || id.startsWith("android-live2d-")) {
            return false;
        }

        return true;
    }

    private String getEffectiveNativeUserId() {
        return firstNotEmpty(
                loginUserId,
                appUserId,
                visitorId,
                "android-live2d-" + System.currentTimeMillis()
        );
    }

    private void resetSession() {
        // 如果外部明确传入可用的 AI 对话ID，就沿用它；否则每次新开数字人生成新的 guide 会话
        if (isUsableGuideConversationId(conversationId)) {
            sessionId = conversationId.trim();
            Log.d(TAG, "沿用已有 AI 对话 sessionId = " + sessionId
                    + ", appAuthSessionId = " + appAuthSessionId);
            return;
        }

        String base = getTargetName();
        if (base == null || base.trim().length() == 0) {
            base = "general";
        }

        sessionId = "guide-" + Math.abs(base.hashCode()) + "-" + System.currentTimeMillis();
        conversationId = sessionId;

        Log.d(TAG, "生成新的 AI 对话 sessionId = " + sessionId
                + ", appAuthSessionId = " + appAuthSessionId);
    }

    private String getTargetName() {
        if (scenicName != null && scenicName.trim().length() > 0) return scenicName.trim();
        if (spotName != null && spotName.trim().length() > 0) return spotName.trim();
        if (areaName != null && areaName.trim().length() > 0) return areaName.trim();
        if (contextName != null && contextName.trim().length() > 0) return contextName.trim();
        return "通用导览";
    }

    private boolean isOnsiteMode() {
        return "onsite".equals(mode) || "gps-onsite-guide".equals(entry);
    }

    private String getGuideTitleText() {
        if (isOnsiteMode()) {
            return "AI 数字人现场导览";
        }
        return "AI 数字人导览助手";
    }

    private String getOnlineStatusText() {
        if (isOnsiteMode()) {
            return "● 现场";
        }
        return "● 在线";
    }

    private String getTopTargetText() {
        String target = getTargetName();

        if (isOnsiteMode()) {
            String text = "现场导览模式 · 已进入：" + target;

            if ("gps".equals(trigger)) {
                text += " · GPS识别";
            }

            if (distance != null && distance.trim().length() > 0) {
                text += " · 距离中心约" + distance + "米";
            }

            return text;
        }

        if ("park".equals(contextType)) return "当前景区：" + target;
        if ("scenic".equals(contextType)) return "当前景点：" + target;
        if ("route".equals(contextType)) return "智能路线推荐";

        return "行前咨询模式 · 当前导览：" + target;
    }

    private boolean fromMapEntry() {
        return "map-park-guide".equals(entry)
                || "map-scenic-guide".equals(entry)
                || "map".equals(trigger);
    }

    private String getAreaDisplayName() {
        if (areaName != null && areaName.trim().length() > 0) {
            return areaName.trim();
        }

        if ("park".equals(contextType) && contextName != null && contextName.trim().length() > 0) {
            return contextName.trim();
        }

        if (isOnsiteMode()) {
            return getTargetName();
        }

        return "当前景区";
    }

    private String getSpotDisplayName() {
        if (spotName != null && spotName.trim().length() > 0) {
            return spotName.trim();
        }

        if ("scenic".equals(contextType) && contextName != null && contextName.trim().length() > 0) {
            return contextName.trim();
        }

        if ("scenic".equals(contextType) && scenicName != null && scenicName.trim().length() > 0) {
            return scenicName.trim();
        }

        return "";
    }

    private String getMapCardTitleText() {
        if ("scenic".equals(contextType) || getSpotDisplayName().length() > 0) {
            return "景点位置与讲解";
        }

        if (isOnsiteMode()) {
            return "现场地图与路线";
        }

        if ("park".equals(contextType)) {
            return "景区地图与路线";
        }

        return "导览地图";
    }

    private String getMapCardStatusText() {
        if (isOnsiteMode()) {
            return "GPS 已识别";
        }

        if (fromMapEntry()) {
            return "地图已同步";
        }

        return "可查看";
    }

    private String getMapCardDescText() {
        String area = getAreaDisplayName();
        String spot = getSpotDisplayName();

        if (spot.length() > 0) {
            return "当前讲解：" + spot + "，所属景区：" + area;
        }

        if (isOnsiteMode()) {
            return "已识别你位于「" + area + "」，可结合当前位置进行现场讲解。";
        }

        if ("park".equals(contextType)) {
            return "当前景区：" + area + "，可继续咨询景区介绍、游览顺序和服务信息。";
        }

        return "可从景区详情或现场地图进入具体景区导览。";
    }

    private String getMapCardMetaText() {
        if (latitude != null && latitude.trim().length() > 0
                && longitude != null && longitude.trim().length() > 0) {
            return "定位：已同步 · 路线：等待景点坐标完善";
        }

        if (fromMapEntry()) {
            return "地图：已同步 · 路线：等待景点坐标完善";
        }

        return "定位：未同步 · 可返回 APP 查看景区地图";
    }

    private void updateMapCardText() {
        if (mapCardTitleText != null) {
            mapCardTitleText.setText(getMapCardTitleText());
        }

        if (mapCardStatusText != null) {
            mapCardStatusText.setText(getMapCardStatusText());
            mapCardStatusText.setTextColor(isOnsiteMode() ? Color.rgb(22, 163, 74) : Color.rgb(47, 128, 237));
        }

        if (mapCardDescText != null) {
            mapCardDescText.setText(getMapCardDescText());
        }

        if (mapCardMetaText != null) {
            mapCardMetaText.setText(getMapCardMetaText());
        }

        if (mapCardButton != null) {
            mapCardButton.setText("查看地图");
        }
    }

    private void handleMapCardClick() {
        showToast("请返回即境 APP 首页，点击「现场地图」查看景区地图");
    }

    private String getMapParkId() {
        if (areaCode != null && areaCode.trim().length() > 0) {
            return areaCode.trim();
        }

        if (scenicId != null && scenicId.trim().length() > 0 && scenicId.trim().startsWith("AREA_")) {
            return scenicId.trim();
        }

        if ("park".equals(contextType) && scenicId != null && scenicId.trim().length() > 0) {
            return scenicId.trim();
        }

        String target = getTargetName();
        String area = getAreaDisplayName();

        if ("灵山胜境".equals(target) || "灵山胜境".equals(area)) {
            return "AREA_0001";
        }

        if ("拈花湾禅意小镇".equals(target) || "拈花湾禅意小镇".equals(area)) {
            return "AREA_0002";
        }

        return "";
    }

    private void openUniAppMap(String parkId, String parkName) {
        try {
            String finalParkId = parkId == null ? "" : parkId.trim();
            String finalParkName = parkName == null ? "" : parkName.trim();

            String dataUrl =
                    "digitalhuman://map"
                            + "?parkId=" + urlEncode(finalParkId)
                            + "&areaCode=" + urlEncode(finalParkId)
                            + "&areaName=" + urlEncode(finalParkName)
                            + "&latitude=" + urlEncode(latitude)
                            + "&longitude=" + urlEncode(longitude)
                            + "&source=native-live2d";

            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setClassName("com.rjb.digitalhuman", "io.dcloud.PandoraEntry");
            intent.setData(Uri.parse(dataUrl));

            intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK
                            | Intent.FLAG_ACTIVITY_NO_ANIMATION
            );

            showToast("正在打开景区地图");
            startActivity(intent);

            overridePendingTransition(0, 0);
            finish();
        } catch (Exception e) {
            Log.e(TAG, "打开即境地图失败", e);
            showToast("打开地图失败，请确认即境已安装");
        }
    }

    private String urlEncode(String value) {
        try {
            return URLEncoder.encode(value == null ? "" : value, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private String buildNearbyGuideQuestion() {
        String area = getAreaDisplayName();
        String spot = getSpotDisplayName();

        if (spot.length() > 0) {
            return "我现在正在了解" + spot + "，请继续介绍它附近还值得游览的景点和推荐游览顺序。";
        }

        if (isOnsiteMode()) {
            return "我已经到达" + area + "，请结合现场导览模式，介绍我附近值得优先游览的景点。";
        }

        return "请结合" + area + "，为我推荐几个值得优先游览的景点，并说明游览顺序。";
    }

    private void initTtsIfNeeded() {
        if (!ENABLE_NATIVE_TTS) return;
        textToSpeech = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS) {
                    int result = textToSpeech.setLanguage(Locale.CHINESE);
                    ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED;
                    if (ttsReady && pendingTtsText != null && pendingTtsText.trim().length() > 0) {
                        String text = pendingTtsText;
                        pendingTtsText = "";
                        doSpeakText(text);
                    }
                }
            }
        });
    }

    private void speakText(String text) {
        if (!ENABLE_NATIVE_TTS) return;
        if (text == null || text.trim().length() == 0) return;
        if (!ttsReady || textToSpeech == null) {
            pendingTtsText = text;
            return;
        }
        doSpeakText(text);
    }

    private void doSpeakText(String text) {
        if (textToSpeech == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guide-answer");
        } else {
            textToSpeech.speak(text, TextToSpeech.QUEUE_FLUSH, null);
        }
    }

    private void playAnswerVoice(GuideResponse guideResponse) {
        if (guideResponse == null) return;
        String audioUrl = guideResponse.audioUrl == null ? "" : guideResponse.audioUrl.trim();
        if (audioUrl.length() > 0) {
            playAudioUrl(audioUrl, guideResponse.mouthFrames);
            return;
        }
        if (guideResponse.ttsError != null && guideResponse.ttsError.trim().length() > 0) {
            Log.w(TAG, "TTS error from AI service: " + guideResponse.ttsError);
        }
        speakText(guideResponse.answer);
    }

    private void playAudioUrl(String audioUrl, final List<MouthSyncManager.MouthFrame> mouthFrames) {
        try {
            stopCurrentAudio();
            String finalUrl = resolveAudioUrl(audioUrl);
            Log.d(TAG, "播放后端 TTS 音频: " + finalUrl);
            Log.d(TAG, "开始播放音频，mouthFrames 数量: " + (mouthFrames == null ? 0 : mouthFrames.size()));

            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(finalUrl);
            mediaPlayer.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    guideStateText.setText("正在讲解");
                    voiceMainButton.setText("数字人正在讲解...");
                    MouthSyncManager.getInstance().start(mouthFrames);
                    mp.start();
                    forceRenderLive2D();
                }
            });
            mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    MouthSyncManager.getInstance().stop();
                    guideStateText.setText("讲解完成");
                    voiceMainButton.setText("🎙 长按说话");
                    stopCurrentAudio();
                }
            });
            mediaPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    MouthSyncManager.getInstance().stop();
                    Log.e(TAG, "音频播放失败 what=" + what + ", extra=" + extra);
                    guideStateText.setText("语音播放失败");
                    voiceMainButton.setText("🎙 长按说话");
                    stopCurrentAudio();
                    return true;
                }
            });
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            Log.e(TAG, "播放音频异常", e);
            guideStateText.setText("语音播放异常");
            voiceMainButton.setText("🎙 长按说话");
            showToast("语音播放失败");
            stopCurrentAudio();
        }
    }

    private String resolveAudioUrl(String audioUrl) {
        if (audioUrl == null) return "";
        String url = audioUrl.trim();
        if (url.startsWith("http://") || url.startsWith("https://")) return url;
        try {
            URL chatUrl = new URL(GUIDE_CHAT_URL);
            String baseUrl = chatUrl.getProtocol() + "://" + chatUrl.getHost();
            if (chatUrl.getPort() > 0) baseUrl += ":" + chatUrl.getPort();
            if (url.startsWith("/")) return baseUrl + url;
            return baseUrl + "/" + url;
        } catch (Exception e) {
            return url;
        }
    }

    private void stopCurrentAudio() {
        MouthSyncManager.getInstance().stop();
        try {
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.release();
                mediaPlayer = null;
            }
        } catch (Exception ignored) {
            mediaPlayer = null;
        }
        try {
            if (textToSpeech != null) textToSpeech.stop();
        } catch (Exception ignored) {
        }
    }

    private String readStream(InputStream inputStream) throws Exception {
        if (inputStream == null) return "";
        BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) builder.append(line);
        reader.close();
        return builder.toString();
    }

    private Button createQuickButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(13);
        button.setTextColor(Color.rgb(30, 100, 180));
        button.setAllCaps(false);
        button.setBackground(createRoundBg(Color.rgb(232, 243, 255), dp(18)));
        return button;
    }

    private Button createMiniActionButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(12);
        button.setTextColor(Color.rgb(30, 100, 180));
        button.setAllCaps(false);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(createRoundBg(Color.rgb(225, 240, 255), dp(16)));
        return button;
    }

    private GradientDrawable createRoundBg(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private GradientDrawable createStrokeRoundBg(int color, int strokeColor, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), strokeColor);
        return drawable;
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    private String safeString(String value) {
        return value == null ? "" : value;
    }

    private void scrollAnswerToTop() {
        if (answerScrollView == null) return;
        answerScrollView.post(new Runnable() {
            @Override
            public void run() {
                answerScrollView.fullScroll(View.FOCUS_UP);
            }
        });
    }

    private void showToast(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void hideKeyboard() {
        try {
            InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View currentFocus = getCurrentFocus();
            if (manager != null && currentFocus != null) {
                manager.hideSoftInputFromWindow(currentFocus.getWindowToken(), 0);
            }
        } catch (Exception ignored) {
        }
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            );
        } else {
            if (getWindow().getInsetsController() != null) {
                getWindow().getInsetsController().hide(
                        WindowInsets.Type.navigationBars() | WindowInsets.Type.statusBars()
                );
                getWindow().getInsetsController().setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                );
            }
        }
    }

    private void forceRenderLive2D() {
        try {
            if (glSurfaceView != null) {
                glSurfaceView.onResume();
                glSurfaceView.requestRender();
            }
        } catch (Exception e) {
            Log.e(TAG, "强制刷新 Live2D 失败", e);
        }
    }

    private void applyAvatarToLive2D(final String reason) {
        final String finalAvatarId = firstNotEmpty(avatarId, "guide_default_01");
        final String finalClothesMode = firstNotEmpty(clothesMode, "");

        if (glSurfaceView != null) {
            glSurfaceView.queueEvent(new Runnable() {
                @Override
                public void run() {
                    try {
                        LAppLive2DManager.getInstance().changeSceneByAvatarId(finalAvatarId, finalClothesMode);
                        Log.d(TAG, "已切换 Live2D 数字人: avatarId=" + finalAvatarId
                                + ", clothesMode=" + finalClothesMode
                                + ", reason=" + reason);

                        if (glSurfaceView != null) {
                            glSurfaceView.requestRender();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "切换 Live2D 数字人失败: avatarId=" + finalAvatarId
                                + ", clothesMode=" + finalClothesMode
                                + ", reason=" + reason, e);
                    }
                }
            });
        } else {
            Log.d(TAG, "glSurfaceView 为空，暂不切换数字人: avatarId=" + finalAvatarId
                    + ", clothesMode=" + finalClothesMode
                    + ", reason=" + reason);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD_AUDIO_PERMISSION) {
            voiceFlowActive = false;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                showToast("录音权限已开启，请重新长按说话");
            } else {
                showToast("需要录音权限才能使用语音导览");
            }
            forceRenderLive2D();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleGuideIntent(intent);
        resetSession();
        hasPlayedWelcome = false;
        voiceFlowActive = false;

        // Activity 被复用打开时，根据新的 avatarId 重新切换数字人
        applyAvatarToLive2D("onNewIntent");

        if (titleText != null) titleText.setText(getGuideTitleText());
        if (onlineText != null) {
            onlineText.setText(getOnlineStatusText());
            onlineText.setTextColor(isOnsiteMode() ? Color.rgb(24, 179, 104) : Color.rgb(47, 128, 237));
        }
        if (targetText != null) targetText.setText(getTopTargetText());
        updateMapCardText();
        if (guideStateText != null) guideStateText.setText("已切换导览对象");
        if (questionInput != null) questionInput.setText("");
        if (answerText != null) showWelcomeMessage();

        if (autoQuestion != null && autoQuestion.trim().length() > 0) {
            questionInput.setText(autoQuestion);
            askGuide(autoQuestion);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        LAppDelegate.getInstance().onStart(this);

        // Activity 首次启动时，根据 uni-app 传入的 avatarId 切换数字人
        applyAvatarToLive2D("onStart");
    }

    @Override
    protected void onResume() {
        super.onResume();
        forceRenderLive2D();
        hideSystemBars();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (voiceFlowActive || recording) {
            Log.d(TAG, "语音流程中，跳过 Live2D onPause，避免黑屏");
            return;
        }
        if (glSurfaceView != null) glSurfaceView.onPause();
        LAppDelegate.getInstance().onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (voiceFlowActive || recording) {
            Log.d(TAG, "语音流程中，跳过 Live2D onStop，避免黑屏");
            return;
        }
        LAppDelegate.getInstance().onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        releaseRecorder();
        stopCurrentAudio();
        if (textToSpeech != null) {
            textToSpeech.shutdown();
            textToSpeech = null;
        }
        LAppDelegate.getInstance().onDestroy();
    }

    private static class GuideResponse {
        String questionText = "";
        String answer = "";
        String audioUrl = "";
        String conversationId = "";
        String messageId = "";
        String ttsError = "";
        List<String> suggestions = new ArrayList<>();
        List<MouthSyncManager.MouthFrame> mouthFrames = new ArrayList<>();
    }
}