package com.skbubblegun.letrasspotify;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Botão "de hardware": uma pílula em relevo com legenda embaixo (PLAY/PAUSE ou ícone).
 * Ao tocar, a pílula afunda, vibra e dispara o clique na hora.
 */
final class PillButton extends LinearLayout {
    static final int PLAY = 0, PREV = 1, NEXT = 2;

    private final int kind;
    private final View pill;
    private TextView caption;
    private MediaIconView icon;
    private boolean touching;
    private String shownCaption = "PLAY";

    PillButton(Context context, int kind) {
        super(context);
        this.kind = kind;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setClickable(true);
        setHapticFeedbackEnabled(true);
        setClipChildren(false);
        setClipToPadding(false);
        int d = Ui.dp(context, 1);
        setPadding(Ui.dp(context, 14), Ui.dp(context, 8), Ui.dp(context, 14), Ui.dp(context, 4));
        pill = new View(context);
        pill.setElevation(d * 5f);
        addView(pill, new LayoutParams(Ui.dp(context, 58), Ui.dp(context, 30)));
        if (kind == PLAY) {
            caption = new TextView(context);
            caption.setText(shownCaption);
            caption.setTextSize(11);
            caption.setLetterSpacing(0.1f);
            caption.setTypeface(Ui.medium());
            LayoutParams lp = new LayoutParams(-2, -2);
            lp.topMargin = Ui.dp(context, 8);
            addView(caption, lp);
        } else {
            icon = new MediaIconView(context, kind == PREV ? MediaIconView.PREV : MediaIconView.NEXT);
            icon.setEnabled(false); // os toques ficam com o botão
            LayoutParams lp = new LayoutParams(Ui.dp(context, 28), Ui.dp(context, 28));
            lp.topMargin = Ui.dp(context, 5);
            addView(icon, lp);
        }
    }

    void applyTheme(int background, int foreground) {
        boolean light = Color.red(background) * 0.3f + Color.green(background) * 0.59f + Color.blue(background) * 0.11f > 150f;
        int fill = Ui.blend(background, Color.BLACK, light ? 0.1f : 0.32f);
        int edge = light ? Color.argb(40, 0, 0, 0) : Color.argb(26, 255, 255, 255);
        pill.setBackground(Ui.rect(fill, Ui.dp(getContext(), 15), Math.max(1, Ui.dp(getContext(), 1)), edge));
        if (caption != null) caption.setTextColor(foreground);
        if (icon != null) icon.setColors(foreground, Color.TRANSPARENT);
    }

    /** Legenda do botão central: mostra a ação que ele vai fazer. */
    void setPlaying(boolean playing) {
        if (caption == null) return;
        String next = playing ? "PAUSE" : "PLAY";
        if (next.equals(shownCaption)) return;
        shownCaption = next;
        Ui.swapText(caption, next, true, Ui.dp(getContext(), 4));
    }

    @Override public boolean performClick() {
        if (icon != null) icon.bump(kind == PREV ? -1f : 1f);
        return super.performClick();
    }

    private void release() {
        pill.animate().translationY(0f).translationZ(0f).scaleX(1f).scaleY(1f).setDuration(300)
                .setInterpolator(new OvershootInterpolator(3f)).start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = true;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                pill.animate().translationY(Ui.dp(getContext(), 2)).translationZ(-Ui.dp(getContext(), 3))
                        .scaleX(0.96f).scaleY(0.94f).setDuration(80).setInterpolator(new DecelerateInterpolator()).start();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touching && (e.getX() < 0 || e.getX() > getWidth() || e.getY() < 0 || e.getY() > getHeight())) {
                    touching = false;
                    release();
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean fire = touching;
                touching = false;
                release();
                if (fire) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                release();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }
}
