package app.pulse.screentime;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.function.Consumer;

/** The app's own pop-ups (confirm, text input, date range), drawn in the app's colours. */
final class Sheet {

    private Sheet() {
    }

    // ------------------------------------------------------------ frame

    private static Dialog frame(Ui ui, View content) {
        Dialog d = new Dialog(ui.act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = ui.vbox();
        card.setBackground(ui.rect(ui.card, 28));
        card.setPadding(ui.dp(22), ui.dp(22), ui.dp(22), ui.dp(16));
        card.addView(content, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setDimAmount(0.55f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            int width = Math.min(ui.act.getResources().getDisplayMetrics().widthPixels - ui.dp(40), ui.dp(380));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        return d;
    }

    private static TextView button(Ui ui, String label, int fg, int bg, Runnable r) {
        TextView t = ui.text(label, 14, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(ui.dp(20), 0, ui.dp(20), 0);
        if (bg != 0) t.setBackground(ui.rect(bg, 20));
        t.setMinHeight(ui.dp(40));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private static LinearLayout buttons(Ui ui, View... bs) {
        LinearLayout row = ui.hbox();
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(0, ui.dp(18), 0, 0);
        for (int i = 0; i < bs.length; i++) {
            row.addView(bs[i], ui.lp(-2, ui.dp(40), 0, i == 0 ? 0 : 8, 0, 0, 0));
        }
        return row;
    }

    // ------------------------------------------------------------ confirm

    static void confirm(Ui ui, String title, String message, String ok, int okColor, Runnable onOk) {
        LinearLayout c = ui.vbox();
        c.addView(ui.text(title, 20, ui.text, true));
        TextView m = ui.text(message, 14, ui.text2, false);
        m.setLineSpacing(0, 1.15f);
        m.setPadding(0, ui.dp(10), 0, 0);
        c.addView(m);
        final Dialog d = frame(ui, c);
        c.addView(buttons(ui,
                button(ui, "Cancel", ui.text2, 0, d::dismiss),
                button(ui, ok, 0xFFFFFFFF, okColor, () -> {
                    d.dismiss();
                    onOk.run();
                })));
        d.show();
    }

    // ------------------------------------------------------------ choose

    /** A list of options; tapping one closes the pop-up and reports its index. */
    static void choose(Ui ui, String title, String note, String[] options, int selected, IntConsumer onPick) {
        LinearLayout c = ui.vbox();
        c.addView(ui.text(title, 20, ui.text, true));
        if (note != null) {
            TextView m = ui.text(note, 13, ui.text2, false);
            m.setPadding(0, ui.dp(6), 0, 0);
            c.addView(m);
        }
        final Dialog d = frame(ui, c);
        LinearLayout list = ui.vbox();
        list.setPadding(0, ui.dp(12), 0, 0);
        for (int i = 0; i < options.length; i++) {
            final int k = i;
            boolean on = i == selected;
            TextView t = ui.text(options[i] + (on ? "   ✓" : ""), 16, on ? ui.primary : ui.text, on);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(ui.dp(48));
            t.setPadding(ui.dp(16), 0, ui.dp(16), 0);
            t.setBackground(ui.rect(on ? ui.chip : 0, 16));
            t.setOnClickListener(v -> {
                d.dismiss();
                onPick.accept(k);
            });
            list.addView(t, ui.lp(-1, -2, 0, 0, 2, 0, 0));
        }
        c.addView(list);
        c.addView(buttons(ui, button(ui, "Cancel", ui.text2, 0, d::dismiss)));
        d.show();
    }

    // ------------------------------------------------------------ dropdown

    /** A small menu that opens right under `anchor`, lined up with its nearer screen edge and closes after one pick. */
    static void dropdown(Ui ui, View anchor, String[] options, int selected, IntConsumer onPick) {
        LinearLayout list = ui.vbox();
        list.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        list.setBackground(ui.rect(ui.card, 16));
        final int w = ui.dp(190);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(list, w, -2, true);
        pw.setBackgroundDrawable(new ColorDrawable(0));
        pw.setElevation(ui.dp(10));
        for (int i = 0; i < options.length; i++) {
            final int k = i;
            boolean on = i == selected;
            TextView t = ui.text(options[i] + (on ? "   ✓" : ""), 15, on ? ui.primary : ui.text, on);
            t.setGravity(Gravity.CENTER_VERTICAL);
            t.setMinHeight(ui.dp(44));
            t.setPadding(ui.dp(14), 0, ui.dp(14), 0);
            t.setBackground(ui.rect(on ? ui.chip : 0, 12));
            t.setOnClickListener(v -> {
                pw.dismiss();
                onPick.accept(k);
            });
            list.addView(t);
        }
        int[] at = new int[2];
        anchor.getLocationOnScreen(at);
        boolean leftHalf = at[0] + anchor.getWidth() / 2 < anchor.getResources().getDisplayMetrics().widthPixels / 2;
        pw.showAsDropDown(anchor, leftHalf ? 0 : anchor.getWidth() - w, ui.dp(4));
    }

    // ------------------------------------------------------------ arrange

    interface Arranged {
        void done(int[] order, boolean[] shown);
    }

    /**
     * Reorder and show/hide a list of sections. Hold the ≡ handle and drag a row to move it; the switch shows or
     * hides it. `order` holds section ids in display order; `shown` is indexed by id. "Reset" restores `defOrder`.
     */
    static void arrange(Ui ui, String title, String note, String[] names, String[] subs, int[] order,
                        boolean[] shown, int[] defOrder, Arranged onDone) {
        final int[] ord = order.clone();
        final boolean[] on = shown.clone();
        LinearLayout c = ui.vbox();
        c.addView(ui.text(title, 20, ui.text, true));
        TextView m = ui.text(note, 13, ui.text2, false);
        m.setPadding(0, ui.dp(6), 0, ui.dp(10));
        c.addView(m);
        final LinearLayout list = ui.vbox();
        c.addView(list);
        final Dialog d = frame(ui, c);
        final int rowH = ui.dp(64), gap = ui.dp(8), pitch = rowH + gap;
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            list.removeAllViews();
            for (int p = 0; p < ord.length; p++) {
                final int id = ord[p];
                final LinearLayout row = ui.hbox();
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setTag(id);
                row.setBackground(ui.rect(ui.bg, 18));

                TextView handle = ui.text("≡", 24, ui.text2, true);
                handle.setGravity(Gravity.CENTER);
                row.addView(handle, new LinearLayout.LayoutParams(ui.dp(48), -1));
                handle.setOnTouchListener(new View.OnTouchListener() {
                    float startY;
                    int cur;

                    @Override
                    public boolean onTouch(View v, MotionEvent e) {
                        switch (e.getActionMasked()) {
                            case MotionEvent.ACTION_DOWN:
                                cur = list.indexOfChild(row);
                                startY = e.getRawY();
                                row.setElevation(ui.dp(8));
                                row.setBackground(ui.rect(ui.chip, 18));
                                list.getParent().requestDisallowInterceptTouchEvent(true);
                                return true;
                            case MotionEvent.ACTION_MOVE: {
                                float dy = e.getRawY() - startY;
                                int target = Math.max(0, Math.min(ord.length - 1, cur + Math.round(dy / pitch)));
                                if (target != cur) {
                                    int moved = ord[cur];
                                    if (target > cur) System.arraycopy(ord, cur + 1, ord, cur, target - cur);
                                    else System.arraycopy(ord, target, ord, target + 1, cur - target);
                                    ord[target] = moved;
                                    list.removeView(row);
                                    list.addView(row, target);
                                    startY += (target - cur) * pitch;
                                    cur = target;
                                    dy = e.getRawY() - startY;
                                }
                                row.setTranslationY(dy);
                                return true;
                            }
                            case MotionEvent.ACTION_UP:
                            case MotionEvent.ACTION_CANCEL:
                                row.animate().translationY(0).setDuration(120).withEndAction(rebuild[0]).start();
                                return true;
                            default:
                                return true;
                        }
                    }
                });

                LinearLayout txt = ui.vbox();
                TextView name = ui.text(names[id], 15, on[id] ? ui.text : ui.text2, true);
                name.setSingleLine(true);
                txt.addView(name);
                TextView sub = ui.text(subs[id], 12, ui.text2, false);
                sub.setSingleLine(true);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                txt.addView(sub);
                row.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

                android.widget.Switch sw = new android.widget.Switch(ui.act);
                sw.setChecked(on[id]);
                sw.setThumbTintList(android.content.res.ColorStateList.valueOf(on[id] ? ui.primary : ui.text2));
                sw.setTrackTintList(android.content.res.ColorStateList.valueOf(Ui.alpha(on[id] ? ui.primary : ui.text2, 90)));
                sw.setOnCheckedChangeListener((b, checked) -> {
                    on[id] = checked;
                    rebuild[0].run();
                });
                row.addView(sw, ui.lp(-2, -2, 0, 0, 0, 14, 0));
                list.addView(row, ui.lp(-1, rowH, 0, 0, 0, 0, 8));
            }
        };
        rebuild[0].run();
        c.addView(buttons(ui,
                button(ui, "Reset", ui.text2, 0, () -> {
                    System.arraycopy(defOrder, 0, ord, 0, ord.length);
                    java.util.Arrays.fill(on, true);
                    rebuild[0].run();
                }),
                button(ui, "Done", ui.onPrimary, ui.primary, () -> {
                    d.dismiss();
                    onDone.done(ord, on);
                })));
        d.show();
    }

    // ------------------------------------------------------------ input

    static void input(Ui ui, String title, String note, String hint, String initial, String ok, Consumer<String> onOk) {
        LinearLayout c = ui.vbox();
        c.addView(ui.text(title, 20, ui.text, true));
        if (note != null) {
            TextView m = ui.text(note, 14, ui.text2, false);
            m.setPadding(0, ui.dp(8), 0, 0);
            c.addView(m);
        }
        final EditText et = new EditText(ui.act);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setHint(hint);
        et.setText(initial);
        et.setSelectAllOnFocus(true);
        et.setSingleLine(true);
        et.setTextColor(ui.text);
        et.setHintTextColor(Ui.alpha(ui.text2, 150));
        et.setTextSize(22);
        et.setBackground(ui.rect(ui.bg, 16));
        et.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        if (android.os.Build.VERSION.SDK_INT >= 29) { // API 29+; older phones keep the default cursor
            GradientDrawable cursor = ui.rect(ui.primary, 1);
            cursor.setSize(ui.dp(2), ui.dp(24));
            et.setTextCursorDrawable(cursor);
        }
        et.setHighlightColor(Ui.alpha(ui.primary, 90));
        c.addView(et, ui.lp(-1, -2, 0, 0, 16, 0, 0));
        final Dialog d = frame(ui, c);
        c.addView(buttons(ui,
                button(ui, "Cancel", ui.text2, 0, d::dismiss),
                button(ui, ok, ui.onPrimary, ui.primary, () -> {
                    d.dismiss();
                    onOk.accept(et.getText().toString().trim());
                })));
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                    | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d.show();
    }

    // ------------------------------------------------------------ date range

    /** Pick a start and end day on one month grid. Keys are yyyymmdd; nothing after maxKey can be chosen. */
    static void range(Ui ui, boolean sundayFirst, int startKey, int endKey, int maxKey, BiConsumer<Integer, Integer> onOk) {
        final int[] st = {startKey, endKey};
        final Calendar[] month = {Periods.fromKey(endKey)};
        month[0].set(Calendar.DAY_OF_MONTH, 1);
        final Locale loc = Locale.getDefault();

        LinearLayout c = ui.vbox();
        c.addView(ui.text("Choose dates", 20, ui.text, true));
        final TextView summary = ui.text("", 14, ui.text2, false);
        summary.setPadding(0, ui.dp(6), 0, ui.dp(12));
        c.addView(summary);

        // Quick picks.
        LinearLayout quick = ui.hbox();
        final int[] days = {7, 14, 30, 90};
        final Runnable[] redraw = new Runnable[1];
        for (int dd : days) {
            TextView q = ui.text(dd + " days", 12, ui.text, true);
            q.setGravity(Gravity.CENTER);
            q.setBackground(ui.rect(ui.chip, 16));
            q.setOnClickListener(v -> {
                st[1] = maxKey;
                st[0] = Periods.keyAdd(maxKey, -(dd - 1));
                month[0] = Periods.fromKey(st[1]);
                month[0].set(Calendar.DAY_OF_MONTH, 1);
                redraw[0].run();
            });
            quick.addView(q, ui.lp(0, ui.dp(32), 1f, 0, 0, 6, 0));
        }
        c.addView(quick);

        // Month header.
        final TextView title = ui.text("", 16, ui.text, true);
        title.setGravity(Gravity.CENTER);
        LinearLayout head = ui.hbox();
        head.setPadding(0, ui.dp(12), 0, ui.dp(4));
        final View prev = ui.chevron(false, true, () -> {
            month[0].add(Calendar.MONTH, -1);
            redraw[0].run();
        });
        final Calendar maxMonth = Periods.fromKey(maxKey);
        maxMonth.set(Calendar.DAY_OF_MONTH, 1);
        final View next = ui.chevron(true, true, () -> {
            if (month[0].before(maxMonth)) {
                month[0].add(Calendar.MONTH, 1);
                redraw[0].run();
            }
        });
        head.addView(prev);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(next);
        c.addView(head);

        // Weekday letters.
        LinearLayout wd = ui.hbox();
        SimpleDateFormat letter = new SimpleDateFormat("EEEEE", loc);
        Calendar probe = Calendar.getInstance();
        probe.set(Calendar.DAY_OF_WEEK, sundayFirst ? Calendar.SUNDAY : Calendar.MONDAY);
        for (int i = 0; i < 7; i++) {
            TextView t = ui.text(letter.format(probe.getTime()), 12, ui.text2, true);
            t.setGravity(Gravity.CENTER);
            wd.addView(t, new LinearLayout.LayoutParams(0, ui.dp(28), 1f));
            probe.add(Calendar.DAY_OF_WEEK, 1);
        }
        c.addView(wd);

        final LinearLayout grid = ui.vbox();
        c.addView(grid);

        final Dialog d = frame(ui, c);
        final TextView apply = button(ui, "Apply", ui.onPrimary, ui.primary, () -> {
            d.dismiss();
            onOk.accept(st[0], st[1] == 0 ? st[0] : st[1]);
        });
        c.addView(buttons(ui, button(ui, "Cancel", ui.text2, 0, d::dismiss), apply));

        final SimpleDateFormat monthFmt = new SimpleDateFormat("MMMM yyyy", loc);
        final SimpleDateFormat dayFmt = new SimpleDateFormat("d MMM", loc);
        final int todayKey = Periods.keyDaysAgo(0);

        redraw[0] = () -> {
            title.setText(monthFmt.format(month[0].getTime()));
            if (st[0] == 0) {
                summary.setText("Tap a start date");
            } else if (st[1] == 0) {
                summary.setText(dayFmt.format(Periods.fromKey(st[0]).getTime()) + " · now tap an end date");
            } else {
                int n = (int) Math.round((Periods.fromKey(st[1]).getTimeInMillis()
                        - Periods.fromKey(st[0]).getTimeInMillis()) / 86400000.0) + 1;
                summary.setText(dayFmt.format(Periods.fromKey(st[0]).getTime()) + "  →  "
                        + dayFmt.format(Periods.fromKey(st[1]).getTime()) + "  ·  " + n + (n == 1 ? " day" : " days"));
            }
            apply.setAlpha(st[0] == 0 ? 0.4f : 1f);

            grid.removeAllViews();
            Calendar first = (Calendar) month[0].clone();
            int lead = sundayFirst ? first.get(Calendar.DAY_OF_WEEK) - 1 : (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            int dim = first.getActualMaximum(Calendar.DAY_OF_MONTH);
            int rows = (lead + dim + 6) / 7;
            for (int r = 0; r < rows; r++) {
                LinearLayout row = ui.hbox();
                for (int col = 0; col < 7; col++) {
                    int day = r * 7 + col - lead + 1;
                    FrameLayoutLike cell = new FrameLayoutLike(ui);
                    if (day >= 1 && day <= dim) {
                        Calendar x = (Calendar) first.clone();
                        x.set(Calendar.DAY_OF_MONTH, day);
                        final int key = Collector.key(x);
                        boolean ok = key <= maxKey;
                        boolean isStart = key == st[0], isEnd = key == st[1];
                        boolean inside = st[0] != 0 && st[1] != 0 && key > st[0] && key < st[1];
                        cell.bind(String.valueOf(day), isStart || isEnd, inside, key == todayKey, ok,
                                st[0] != 0 && st[1] != 0 && st[0] != st[1] ? (isStart ? 1 : isEnd ? 2 : 0) : 0);
                        if (ok) {
                            cell.setOnClickListener(v -> {
                                if (st[0] == 0 || st[1] != 0) {
                                    st[0] = key;
                                    st[1] = 0;
                                } else if (key < st[0]) {
                                    st[0] = key;
                                } else {
                                    st[1] = key;
                                }
                                redraw[0].run();
                            });
                        }
                    }
                    row.addView(cell, new LinearLayout.LayoutParams(0, ui.dp(42), 1f));
                }
                grid.addView(row);
            }
            next.setAlpha(month[0].before(maxMonth) ? 1f : 0.3f);
        };
        redraw[0].run();
        d.show();
    }

    /** One day cell: a circle for the ends, a soft band for days in between, a ring for today. */
    private static final class FrameLayoutLike extends View {
        private final Ui ui;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private String label = "";
        private boolean end, inside, today, enabled = true;
        private int cap; // 1 = band continues to the right, 2 = band continues to the left

        FrameLayoutLike(Ui ui) {
            super(ui.act);
            this.ui = ui;
        }

        void bind(String l, boolean isEnd, boolean isInside, boolean isToday, boolean ok, int capSide) {
            label = l;
            end = isEnd;
            inside = isInside;
            today = isToday;
            enabled = ok;
            cap = capSide;
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f, rad = Math.min(w, h) / 2f - ui.dp(3);
            if (label.isEmpty()) return;
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(ui.chip);
            if (inside) c.drawRect(0, cy - rad, w, cy + rad, p);
            if (cap == 1) c.drawRect(cx, cy - rad, w, cy + rad, p);
            if (cap == 2) c.drawRect(0, cy - rad, cx, cy + rad, p);
            if (end) {
                p.setColor(ui.primary);
                c.drawCircle(cx, cy, rad, p);
            } else if (today) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(ui.dp(1.5f));
                p.setColor(ui.primary);
                c.drawCircle(cx, cy, rad, p);
            }
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            p.setTextSize(ui.dp(14));
            p.setFakeBoldText(end);
            p.setColor(end ? ui.onPrimary : enabled ? ui.text : Ui.alpha(ui.text2, 90));
            c.drawText(label, cx, cy + ui.dp(5), p);
        }
    }
}
