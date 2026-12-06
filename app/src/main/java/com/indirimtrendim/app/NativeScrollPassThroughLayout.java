package com.indirimtrendim.app;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewOutlineProvider;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * Standart ScrollView gibi davranan NativeAdView taşıyıcısı:
 * - Kullanıcı reklama dokunup çekmeden bırakırsa (< touchSlop), dokunuş %100 dokunulmadan doğrudan NativeAdView'a gider.
 * - Kullanıcı reklamın üzerinden parmağını dikey kaydırırsa (> touchSlop), kaydırma hareketini alttaki WebView'a aktarır;
 *   böylece sayfa kaydırma hızı ve akıcılığı hiç kesilmez.
 */
public class NativeScrollPassThroughLayout extends FrameLayout {

    private final int touchSlop;
    private float downX;
    private float downY;
    private float lastY;
    private boolean isDragging;
    private WebView targetWebView;

    public NativeScrollPassThroughLayout(Context context) {
        this(context, null);
    }

    public NativeScrollPassThroughLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public NativeScrollPassThroughLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClipChildren(true);
        setClipToPadding(true);
        setOutlineProvider(ViewOutlineProvider.BOUNDS);
        setClipToOutline(true);
    }

    public void setTargetWebView(WebView webView) {
        this.targetWebView = webView;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            lastY = downY;
            isDragging = false;
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(ev.getX() - downX);
            float dy = Math.abs(ev.getY() - downY);
            if (dy > touchSlop && dy > dx) {
                isDragging = true;
                lastY = ev.getY();
                return true;
            }
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            isDragging = false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!isDragging || targetWebView == null) {
            return false;
        }
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            float y = ev.getY();
            int dy = Math.round(lastY - y);
            lastY = y;
            if (dy != 0) {
                int curY = targetWebView.getScrollY();
                int nextY = Math.max(0, curY + dy);
                targetWebView.scrollTo(targetWebView.getScrollX(), nextY);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isDragging = false;
            return true;
        }
        return true;
    }
}
