package de.eknoes.inofficialgolem;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import android.view.Menu;
import android.view.MenuItem;

public class ArticleView extends AppCompatActivity {

    private ArticleFragment articleFragment;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdgeHelper.enable(this);
        setContentView(R.layout.activity_article_view);
        EdgeToEdgeHelper.applyInsets(findViewById(android.R.id.content),
                findViewById(R.id.app_bar), findViewById(R.id.articleFragment));
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        Intent intent = getIntent();
        Uri url = intent.getData();
        boolean forceWebview = intent.getBooleanExtra(ArticleFragment.FORCE_WEBVIEW, false);
        boolean noArticle = intent.getBooleanExtra(ArticleFragment.NO_ARTICLE, false);

        articleFragment = ArticleFragment.newInstance(url.toString(), forceWebview, noArticle);

        getSupportFragmentManager().beginTransaction().replace(R.id.articleFragment, articleFragment).commit();

        // Back first navigates back inside the article WebView, then leaves the activity.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!articleFragment.handleBackPressed()) {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });

    }

    /**
     * Up returns to the list that is already open, like Back, so it keeps its scroll position.
     * Navigating up to the manifest parent would replace that list with a new one at the top.
     * Only when this screen was opened from outside the app (a golem.de link) is there no list
     * to return to; then Up opens the list as before.
     */
    @Override
    public boolean onSupportNavigateUp() {
        Intent upIntent = getSupportParentActivityIntent();
        if (isTaskRoot() || upIntent == null || supportShouldUpRecreateTask(upIntent)) {
            return super.onSupportNavigateUp();
        }
        finish();
        return true;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.menu_articleview, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // Handle action bar item clicks here. The action bar will
        // automatically handle clicks on the Home/Up button, so long
        // as you specify a parent activity in AndroidManifest.xml.
        int id = item.getItemId();

        if (id == R.id.action_settings) {
            Intent i = new Intent(this, SettingsActivity.class);
            startActivity(i);
        }

        return super.onOptionsItemSelected(item);
    }
}
