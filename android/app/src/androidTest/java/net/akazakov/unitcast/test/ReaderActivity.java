package net.akazakov.unitcast.test;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Shows the file that it gets. In Java, because the APK of the tests has no library of Kotlin for its own process. */
public class ReaderActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText(read(getIntent().getParcelableExtra(Intent.EXTRA_STREAM)));
        ScrollView page = new ScrollView(this);
        page.addView(text);
        setContentView(page);
    }

    private String read(Uri file) {
        try (InputStream input = getContentResolver().openInputStream(file)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] part = new byte[8192];
            for (int count = input.read(part); count >= 0; count = input.read(part)) bytes.write(part, 0, count);
            return bytes.toString("UTF-8");
        } catch (IOException | RuntimeException failure) {
            return "The file cannot be read: " + failure;
        }
    }
}
