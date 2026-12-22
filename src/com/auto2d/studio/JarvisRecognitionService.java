package com.auto2d.studio;

import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.RecognitionService;
import java.util.ArrayList;

/**
 * Required RecognitionService bound alongside VoiceInteractionService on Android 10-16
 * so the OS Digital Assistant role (ROLE_ASSISTANT) validates cleanly.
 */
public class JarvisRecognitionService extends RecognitionService {

    private SpeechRecognizer delegate;

    @Override
    protected void onStartListening(Intent recognizerIntent, Callback listener) {
        try {
            if (delegate == null && SpeechRecognizer.isRecognitionAvailable(this)) {
                delegate = SpeechRecognizer.createSpeechRecognizer(this);
            }
            if (delegate == null) {
                listener.error(SpeechRecognizer.ERROR_CLIENT);
                return;
            }
            delegate.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {
                    try { listener.readyForSpeech(params != null ? params : new Bundle()); } catch (Exception ignored) {}
                }
                @Override public void onBeginningOfSpeech() {
                    try { listener.beginningOfSpeech(); } catch (Exception ignored) {}
                }
                @Override public void onRmsChanged(float rmsdB) {
                    try { listener.rmsChanged(rmsdB); } catch (Exception ignored) {}
                }
                @Override public void onBufferReceived(byte[] buffer) {
                    try { listener.bufferReceived(buffer); } catch (Exception ignored) {}
                }
                @Override public void onEndOfSpeech() {
                    try { listener.endOfSpeech(); } catch (Exception ignored) {}
                }
                @Override public void onError(int error) {
                    try { listener.error(error); } catch (Exception ignored) {}
                }
                @Override public void onResults(Bundle results) {
                    try { listener.results(results != null ? results : new Bundle()); } catch (Exception ignored) {}
                }
                @Override public void onPartialResults(Bundle partialResults) {
                    try { listener.partialResults(partialResults != null ? partialResults : new Bundle()); } catch (Exception ignored) {}
                }
                @Override public void onEvent(int eventType, Bundle params) {}
            });
            Intent i = recognizerIntent != null ? new Intent(recognizerIntent) : new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            delegate.startListening(i);
        } catch (Exception e) {
            try { listener.error(SpeechRecognizer.ERROR_CLIENT); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onCancel(Callback listener) {
        if (delegate != null) {
            try { delegate.cancel(); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onStopListening(Callback listener) {
        if (delegate != null) {
            try { delegate.stopListening(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        if (delegate != null) {
            try { delegate.destroy(); } catch (Exception ignored) {}
            delegate = null;
        }
        super.onDestroy();
    }
}
