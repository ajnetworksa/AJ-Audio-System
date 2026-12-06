package com.ajnetwork.ajpanel;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Share target "Play in my rooms": the YouTube app (or a browser) shares a link → AJ Panel plays it through Music
 * Assistant on where this room plays now (C16). Invisible; hands over to the Music screen and closes.
 */
public class LinkActivity extends Activity {
    static final String EXTRA = "aj_play_link";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        String text = i == null ? null : i.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null && i != null && i.getData() != null) text = i.getData().toString();
        YouTube.Link l = YouTube.parse(text);
        if (l == null) {
            Toast.makeText(this, Lang.tr("Only YouTube links can be played in the rooms"), Toast.LENGTH_LONG).show();
        } else {
            String title = i.getStringExtra(Intent.EXTRA_SUBJECT);
            startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA, text).putExtra(EXTRA + "_title", title == null ? "" : title));
        }
        finish();
    }
}
