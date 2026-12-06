package com.snovosk.zlazy;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int BG = Color.rgb(0x13, 0x14, 0x17);
    private static final int CARD = Color.rgb(0x1E, 0x1F, 0x23);
    private static final int FIELD = Color.rgb(0x21, 0x22, 0x27);
    private static final int ACCENT = Color.rgb(0xE8, 0x72, 0x0C);
    private static final int TEXT = Color.rgb(0xED, 0xEF, 0xF3);
    private static final int MUTED = Color.rgb(0x9A, 0x9B, 0xA4);
    private static final int OK = Color.rgb(0x65, 0xC9, 0x83);
    private static final int ERROR = Color.rgb(0xE0, 0x65, 0x65);

    private final Handler handler = new Handler();
    private SharedPreferences preferences;
    private Spinner strategySpinner;
    private TextView statusView;
    private TextView networkView;
    private TextView versionView;
    private Button toggleButton;
    private boolean updating;
    private String strategySignature = "";

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            readStatus();
            handler.postDelayed(refresh, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences("config", MODE_PRIVATE);
        if (preferences.getBoolean("enabled", true)) {
            startService(new Intent(this, EngineService.class).setAction(EngineService.ACTION_START));
        }
        setContentView(createContent());
        handler.post(refresh);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refresh);
        super.onDestroy();
    }

    private View createContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(20), dp(24), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        TextView title = text("zlazy", 26, TEXT);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView subtitle = text("autonomous zapret", 13, MUTED);
        subtitle.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(subtitle);
        statusView = text("Starting…", 15, ACCENT);
        statusView.setPadding(0, dp(20), 0, dp(12));
        root.addView(statusView);

        strategySpinner = addSpinner(root, "strategy", new ArrayList<>());
        addSpinner(root, "game filter", options(new String[]{"disabled", "all", "tcp", "udp"}, new String[]{"disabled", "tcp and udp", "tcp", "udp"}));
        addSpinner(root, "ipset list", options(new String[]{"none", "any", "loaded"}, new String[]{"none", "any", "loaded"}));
        addSpinner(root, "test schedule", options(new String[]{"onboot", "every3days", "weekly", "monthly"}, new String[]{"On system startup", "Every 2-3 days", "Weekly", "Monthly"}));

        networkView = text("1.1.1.1 —    8.8.8.8 —", 14, TEXT);
        networkView.setPadding(0, dp(18), 0, dp(8));
        root.addView(networkView);
        versionView = text("zapret v—\nzlazy v—", 12, MUTED);
        versionView.setPadding(0, 0, 0, dp(18));
        root.addView(versionView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addButton(buttons, "Retest", v -> command(EngineService.ACTION_RETEST, null, null, null));
        toggleButton = addButton(buttons, "Stop", v -> toggle());
        addButton(buttons, "GitHub", v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/snovosk/zapret-lazy"))));
        return scroll;
    }

    private Spinner addSpinner(LinearLayout root, String caption, List<Option> options) {
        TextView label = text(caption, 13, MUTED);
        label.setPadding(0, dp(12), 0, dp(4));
        root.addView(label);
        Spinner spinner = new Spinner(this);
        spinner.setBackground(fieldBackground());
        spinner.setPadding(dp(12), dp(8), dp(12), dp(8));
        OptionAdapter adapter = new OptionAdapter(options);
        spinner.setAdapter(adapter);
        spinner.setTag(caption);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (updating || options.isEmpty()) {
                    return;
                }
                Option selected = options.get(position);
                if (caption.equals("strategy")) {
                    command(EngineService.ACTION_SWITCH, "name", selected.value, null);
                } else {
                    String option = caption.equals("game filter") ? "gameFilterMode" : caption.equals("ipset list") ? "ipsetMode" : "testSchedule";
                    command(EngineService.ACTION_OPTION, "option", option, selected.value);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        root.addView(spinner, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return spinner;
    }

    private Button addButton(LinearLayout root, String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(TEXT);
        button.setBackground(fieldBackground());
        button.setMinHeight(dp(48));
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        params.setMargins(dp(4), dp(6), dp(4), 0);
        root.addView(button, params);
        return button;
    }

    private void toggle() {
        boolean enabled = preferences.getBoolean("enabled", true);
        if (enabled) {
            command(EngineService.ACTION_STOP, null, null, null);
        } else {
            startService(new Intent(this, EngineService.class).setAction(EngineService.ACTION_START));
        }
        toggleButton.setText(enabled ? "Start" : "Stop");
    }

    private void command(String action, String key, String value, String ignored) {
        Intent intent = new Intent(this, EngineService.class).setAction(action);
        if (key != null) {
            intent.putExtra(key, value);
        }
        if (action.equals(EngineService.ACTION_OPTION)) {
            intent.putExtra("value", ignored);
        }
        startService(intent);
    }

    private void readStatus() {
        try {
            File file = new File(getFilesDir(), "status.json");
            if (!file.isFile()) {
                return;
            }
            JSONObject status = new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            String phase = status.optString("phase", "unknown");
            statusView.setText(status.optString("message", phase));
            statusView.setTextColor(phase.equals("error") ? ERROR : phase.equals("monitoring") ? OK : ACCENT);
            toggleButton.setText(preferences.getBoolean("enabled", true) ? "Stop" : "Start");

            JSONObject network = status.optJSONObject("network");
            if (network != null) {
                networkView.setText(networkText(network.optJSONArray("samples"), network.optBoolean("up")));
            }
            versionView.setText("zapret v" + status.optString("payloadVersion", "—") + "\nzlazy v" + status.optString("appVersion", "—"));
            updateStrategySpinner(status);
            updateOptionSpinner("game filter", status.optString("gameFilterMode", "all"));
            updateOptionSpinner("ipset list", status.optString("ipsetMode", "any"));
            updateOptionSpinner("test schedule", status.optString("testSchedule", "onboot"));
        } catch (Exception ignored) {
        }
    }

    private void updateStrategySpinner(JSONObject status) {
        JSONArray green = status.optJSONArray("greenStrategies");
        List<Option> options = new ArrayList<>();
        String active = status.optString("activeStrategy", "");
        if (green != null) {
            for (int i = 0; i < green.length(); i++) {
                String name = green.optString(i);
                options.add(new Option(name, shortName(name)));
            }
        }
        if (options.isEmpty()) {
            options.add(new Option("", "(no green strategies)"));
        }
        String signature = options.toString();
        if (!signature.equals(strategySignature)) {
            strategySignature = signature;
            strategySpinner.setAdapter(new OptionAdapter(options));
        }
        selectValue(strategySpinner, active);
    }

    private void updateOptionSpinner(String caption, String value) {
        View view = findSpinner(caption);
        if (view instanceof Spinner) {
            selectValue((Spinner) view, value);
        }
    }

    private View findSpinner(String caption) {
        return strategySpinner.getRootView().findViewWithTag(caption);
    }

    private void selectValue(Spinner spinner, String value) {
        OptionAdapter adapter = (OptionAdapter) spinner.getAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i).value.equals(value)) {
                if (spinner.getSelectedItemPosition() != i) {
                    updating = true;
                    spinner.setSelection(i);
                    spinner.post(() -> updating = false);
                }
                return;
            }
        }
    }

    private String networkText(JSONArray samples, boolean up) {
        List<String> values = new ArrayList<>();
        if (samples != null) {
            for (int i = 0; i < samples.length(); i++) {
                JSONObject sample = samples.optJSONObject(i);
                if (sample != null) {
                    String latency = sample.has("ms") && !sample.isNull("ms") ? sample.optString("ms") + " ms" : "—";
                    values.add(sample.optString("target") + " " + latency);
                }
            }
        }
        return values.isEmpty() ? "network —" : String.join("    ", values);
    }

    private static String shortName(String name) {
        String base = name.endsWith(".bat") ? name.substring(0, name.length() - 4) : name;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("^general\\s*\\((.+)\\)$").matcher(base);
        return matcher.matches() ? matcher.group(1) : base.equals("general") ? "base" : base;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private GradientDrawable fieldBackground() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(FIELD);
        drawable.setCornerRadius(dp(6));
        drawable.setStroke(dp(1), ACCENT);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static List<Option> options(String[] values, String[] labels) {
        List<Option> result = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            result.add(new Option(values[i], labels[i]));
        }
        return result;
    }

    private static final class Option {
        final String value;
        final String label;

        Option(String value, String label) {
            this.value = value;
            this.label = label;
        }

        @Override
        public String toString() {
            return value + ":" + label;
        }
    }

    private final class OptionAdapter extends ArrayAdapter<Option> {
        OptionAdapter(List<Option> items) {
            super(MainActivity.this, 0, items);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            return optionView(position, convertView);
        }

        @Override
        public View getDropDownView(int position, View convertView, ViewGroup parent) {
            return optionView(position, convertView);
        }

        private View optionView(int position, View convertView) {
            TextView view = convertView instanceof TextView ? (TextView) convertView : new TextView(MainActivity.this);
            view.setText(getItem(position).label);
            view.setTextColor(TEXT);
            view.setTextSize(15);
            view.setPadding(dp(12), dp(14), dp(12), dp(14));
            view.setBackgroundColor(FIELD);
            return view;
        }
    }
}
