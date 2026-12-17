package de.eknoes.inofficialgolem;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.util.Log;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.android.volley.toolbox.ImageLoader;
import com.google.android.material.snackbar.Snackbar;
import com.android.volley.toolbox.NetworkImageView;
import com.android.volley.toolbox.Volley;

import org.jetbrains.annotations.NotNull;

import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import de.eknoes.inofficialgolem.updater.GolemFetcher;
import de.eknoes.inofficialgolem.utils.NetworkUtils;

/**
 * A placeholder fragment containing a simple view.
 */
public class ArticleListFragment extends Fragment {
    private static final String TAG = "ArticleListFragment";
    private static final float READ_ALPHA = 0.5f;
    private GolemFetcher fetcher;
    private ArticleAdapter listAdapter;
    private SwipeRefreshLayout mSwipeLayout;
    private OnArticleSelectedListener mListener;
    private final Runnable reloadList = () -> {
        if (listAdapter != null) {
            listAdapter.reload();
        }
    };

    public ArticleListFragment() {
        super(R.layout.fragment_articlelist);
    }

    @Override
    public void onCreateOptionsMenu(@NotNull Menu menu, @NotNull MenuInflater inflater) {
        super.onCreateOptionsMenu(menu, inflater);
        inflater.inflate(R.menu.menu_articlelist, menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_mark_all_read) {
            markAllRead();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void markAllRead() {
        ArticleRepository repository = ArticleRepository.get(requireContext());
        repository.runAsync(repository::markAllRead, urls -> {
            View view = getView();
            if (view == null) {
                return;
            }
            if (urls.isEmpty()) {
                Snackbar.make(view, R.string.nothing_unread, Snackbar.LENGTH_SHORT).show();
                return;
            }
            Snackbar.make(view, getString(R.string.marked_all_read, urls.size()), Snackbar.LENGTH_LONG)
                    .setAction(R.string.undo, v -> repository.runAsync(() -> repository.setRead(urls, false)))
                    .show();
        });
    }

    @Override
    public void onAttach(@NotNull Context context) {
        super.onAttach(context);
        try {
            mListener = (OnArticleSelectedListener) context;
        } catch (ClassCastException e) {
            throw new ClassCastException(context + " must implement OnArticleSelectedListener");
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        mListener = null;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mSwipeLayout = view.findViewById(R.id.swipeRefresh);
        ListView listView = view.findViewById(R.id.articleList);

        Log.d(TAG, "onStart: Creating Article List Adapter");
        listAdapter = new ArticleAdapter();
        listView.setAdapter(listAdapter);
        listView.setOnItemClickListener((parent, view1, position, id) -> mListener.onArticleSelected(listAdapter.getItem(position).getUrl(), false));
        listView.setOnItemLongClickListener((parent, view12, position, id) -> {
            mListener.onArticleSelected(listAdapter.getItem(position).getUrl(), true);
            return true;
        });

        mSwipeLayout.setOnRefreshListener(new SwipeRefreshLayout.OnRefreshListener() {
            @Override
            public void onRefresh() {
                refresh(true);
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        ArticleRepository repository = ArticleRepository.get(requireContext());
        repository.addListener(reloadList);
        listAdapter.reload();
    }

    @Override
    public void onStop() {
        super.onStop();
        ArticleRepository.get(requireContext()).removeListener(reloadList);
    }

    @Override
    public void onResume() {
        super.onResume();
        long last_refresh = PreferenceManager.getDefaultSharedPreferences(getContext()).getLong("last_refresh", 0);
        int refresh_limit = PreferenceManager.getDefaultSharedPreferences(getContext()).getInt("refresh_limit", 5); //Saved as minutes


        if (refresh_limit != 0 && last_refresh + ((long) refresh_limit * 1000 * 60) < new Date().getTime()) {
            Log.d(TAG, "onCreate: Refresh, last refresh was " + ((new Date().getTime() - last_refresh) / 1000) + "sec ago");
            refresh(false);
        } else {
            Log.d(TAG, "onCreate: No refresh, last refresh was " + (new Date().getTime() - last_refresh) / 1000 + "sec ago");
        }
    }

    void refresh(boolean force) {
        if (!force && PreferenceManager.getDefaultSharedPreferences(getContext()).getBoolean("only_wifi", false)) {
            if (!NetworkUtils.hasWifiConnection(getContext())) {
                return;
            }
        }
        if (fetcher == null || fetcher.getStatus() != AsyncTask.Status.RUNNING) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()) {
                mSwipeLayout.setRefreshing(true);
            }

            fetcher = new GolemFetcher(requireContext(), () -> {
                ArticleRepository.get(requireContext()).articlesUpdated();
                mSwipeLayout.setRefreshing(false);
                return null;
            });
            fetcher.execute();
        }
    }


    public interface OnArticleSelectedListener {
        void onArticleSelected(String articleUrl, boolean forceWebview);

        void onArticleSelected(String articleUrl);
    }

    private class ArticleAdapter extends BaseAdapter {

        private final LayoutInflater inflater;
        private final ImageLoader imgLoader;
        private final Context context;
        private final ArticleRepository repository;
        private List<Article> articles = Collections.emptyList();

        ArticleAdapter() {
            super();
            context = requireContext().getApplicationContext();
            inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            repository = ArticleRepository.get(context);

            imgLoader = new ImageLoader(Volley.newRequestQueue(context), new ImageLoader.ImageCache() {
                private final LruCache<String, Bitmap> mCache = new LruCache<>(10);

                @Override
                public Bitmap getBitmap(String url) {
                    return mCache.get(url);
                }

                @Override
                public void putBitmap(String url, Bitmap bitmap) {
                    mCache.put(url, bitmap);
                }
            });
        }

        /** Loads the articles in the background and shows them when done. */
        void reload() {
            int limit = PreferenceManager.getDefaultSharedPreferences(context).getInt("article_limit", 200);
            repository.runAsync(() -> repository.loadArticles(limit), loaded -> {
                articles = loaded;
                notifyDataSetChanged();
            });
        }

        @Override
        public int getCount() {
            return articles.size();
        }

        @Override
        public Article getItem(int position) {
            return articles.get(position);
        }

        @Override
        public long getItemId(int position) {
            return articles.get(position).getId();
        }

        private ColorStateList themeColor(View view, int attr) {
            TypedValue value = new TypedValue();
            view.getContext().getTheme().resolveAttribute(attr, value, true);
            return value.resourceId != 0
                    ? ContextCompat.getColorStateList(view.getContext(), value.resourceId)
                    : ColorStateList.valueOf(value.data);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;

            if (convertView == null) {
                view = inflater.inflate(R.layout.list_article, parent, false);
            }

            Article art = getItem(position);
            String infoText = String.format(context.getResources().getString(R.string.article_published), DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(art.getDate()));

            TextView teaser = view.findViewById(R.id.articleTeaser);
            TextView title = view.findViewById(R.id.articleTitle);
            TextView subheading = view.findViewById(R.id.articleSubtitle);
            TextView info = view.findViewById(R.id.articleInfo);
            NetworkImageView image = view.findViewById(R.id.articleImage);

            title.setText(art.getTitle());
            subheading.setText(art.getSubheadline());
            teaser.setText(art.getTeaser());
            info.setText(infoText);

            image.setImageUrl(art.getImgUrl(), imgLoader);

            ImageButton star = view.findViewById(R.id.articleStar);
            boolean starred = art.isStarred();
            star.setImageResource(starred ? R.drawable.ic_star : R.drawable.ic_star_border);
            ImageViewCompat.setImageTintList(star, starred
                    ? ColorStateList.valueOf(ContextCompat.getColor(context, R.color.colorAccent))
                    : themeColor(star, android.R.attr.textColorSecondary));
            star.setContentDescription(context.getString(starred ? R.string.action_unstar : R.string.action_star));
            String url = art.getUrl();
            star.setOnClickListener(v -> repository.runAsync(() -> repository.setStarred(url, !starred)));

                        // Read articles are dimmed; views are recycled, so always set the alpha.
            float alpha = art.isRead() ? READ_ALPHA : 1f;
            title.setAlpha(alpha);
            subheading.setAlpha(alpha);
            teaser.setAlpha(alpha);
            info.setAlpha(alpha);
            image.setAlpha(alpha);
            return view;
        }


    }


}
