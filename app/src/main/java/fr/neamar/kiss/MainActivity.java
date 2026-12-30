package fr.neamar.kiss;

import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.view.HapticFeedbackConstants.LONG_PRESS;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.broadcast.IncomingCallHandler;
import fr.neamar.kiss.dataprovider.simpleprovider.SearchProvider;
import fr.neamar.kiss.forwarder.ForwarderManager;
import fr.neamar.kiss.pojo.SearchPojo;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.searcher.QueryInterface;
import fr.neamar.kiss.searcher.SearchHandler;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.ui.AnimatedListView;
import fr.neamar.kiss.ui.KeyboardScrollHider;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.ui.SearchEditText;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.PackageManagerUtils;
import fr.neamar.kiss.utils.Permission;
import fr.neamar.kiss.utils.SystemUiVisibilityHelper;
import fr.neamar.kiss.utils.TrimmingTextChangedListener;

public class MainActivity extends AppCompatActivity implements QueryInterface, KeyboardScrollHider.KeyboardHandler, View.OnTouchListener {

    public static final String START_LOAD = "fr.neamar.summon.START_LOAD";
    public static final String LOAD_OVER = "fr.neamar.summon.LOAD_OVER";
    public static final String REFRESH_FAVORITES = "fr.neamar.summon.REFRESH_FAVORITES";

    protected static final String TAG = MainActivity.class.getSimpleName();

    /**
     * Adapter to display records
     */
    public RecordAdapter adapter;

    /**
     * Store user preferences
     */
    public SharedPreferences prefs;

    /**
     * Receive events from providers
     */
    private BroadcastReceiver mReceiver;

    /**
     * View for the Search text
     */
    public SearchEditText searchEditText;

    /**
     * Main list view
     */
    public AnimatedListView list;
    public View listContainer;
    /**
     * View to display when list is empty
     */
    public View emptyListView;
    /**
     * Utility for automatically hiding the keyboard when scrolling down
     */
    public KeyboardScrollHider hider;

    /**
     * The ViewGroup that wraps the buttons at the right hand side of the searchEditText
     */
    public ViewGroup rightHandSideButtonsWrapper;
    /**
     * Menu button
     */
    public ImageView menuButton;
    /**
     * Kiss bar
     */
    public View kissBar;
    private boolean p3xBarsHidden = false;
    private int p3xSearchVisibility = View.VISIBLE;
    private int p3xFavVisibility = View.VISIBLE;
    /**
     * Favorites bar. Can be either the favorites within the KISS bar,
     * or the external favorites bar (default)
     */
    public RecyclerView favoritesBar;
    /**
     * Progress bar displayed when loading
     */
    private View loaderSpinner;

    /**
     * The ViewGroup that wraps the buttons at the left hand side of the searchEditText
     */
    public ViewGroup leftHandSideButtonsWrapper;
    /**
     * Launcher button, can be clicked to display all apps
     */
    // TODO: Check what's wrong with launcherButton. It is an ImageView, but it's not visible anymore if declared as ImageView here.
    public View launcherButton;

    /**
     * Launcher button's white counterpart, which appears when launcher button is clicked
     */
    public View whiteLauncherButton;
    /**
     * "X" button to empty the search field
     */
    public ImageView clearButton;

    /**
     * SystemUiVisibility helper
     */
    private SystemUiVisibilityHelper systemUiVisibilityHelper;

    /**
     * Should keyboard be shown on focus of window?
     */
    Boolean showKeyboardOnFocus = null;

    /**
     * Is the KISS bar currently displayed?
     * (flag updated before animation is over)
     */
    private boolean isDisplayingKissBar = false;

    private PopupWindow mPopup;

    private ForwarderManager forwarderManager;
    private Permission permissionManager;
    private OnBackPressedCallback onBackPressedCallback;

    /**
     * Called when the activity is first created.
     */
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        /*
         * Initialize preferences
         */
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);
        prefs = PreferenceManager.getDefaultSharedPreferences(this);

        /*
         * Initialize all forwarders
         */
        forwarderManager = new ForwarderManager(this);
        permissionManager = new Permission(this);

        /*
         * Initialize data handler and start loading providers
         */
        IntentFilter intentFilterLoad = new IntentFilter(START_LOAD);
        IntentFilter intentFilterLoadOver = new IntentFilter(LOAD_OVER);
        IntentFilter intentFilterRefresh = new IntentFilter(REFRESH_FAVORITES);
        mReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (REFRESH_FAVORITES.equals(intent.getAction())) {
                    onFavoriteChange();
                    if (prefs.getBoolean("exclude-favorites-history", false)) {
                        // update search to reflect favorite change, if the "exclude favorites" option is active
                        updateSearchRecords();
                    }
                } else if (LOAD_OVER.equalsIgnoreCase(intent.getAction())) {
                    updateSearchRecords();
                    if (!KissApplication.getApplication(context).getDataHandler().isAllProvidersLoaded()) {
                        displayLoader(true);
                    } else {
                        Log.v(TAG, "All providers are done loading.");

                        displayLoader(false);

                        // Run GC once to free all the garbage accumulated during provider initialization
                        System.gc();
                    }
                    // New provider might mean new favorites
                    onFavoriteChange();
                } else if (START_LOAD.equalsIgnoreCase(intent.getAction())) {
                    displayLoader(true);
                    // New provider might mean new favorites
                    onFavoriteChange();
                }
            }
        };

        this.onBackPressedCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                MainActivity.this.handleOnBackPressed();
            }
        };
        getOnBackPressedDispatcher().addCallback(onBackPressedCallback);

        ContextCompat.registerReceiver(this, mReceiver, intentFilterLoad, ContextCompat.RECEIVER_EXPORTED);
        ContextCompat.registerReceiver(this, mReceiver, intentFilterLoadOver, ContextCompat.RECEIVER_EXPORTED);
        ContextCompat.registerReceiver(this, mReceiver, intentFilterRefresh, ContextCompat.RECEIVER_EXPORTED);

        /*
         * Set the view and store all useful components
         */
        setContentView(R.layout.main);
        this.list = this.findViewById(android.R.id.list);
        this.listContainer = (View) this.list.getParent();
        this.emptyListView = this.findViewById(android.R.id.empty);
        this.kissBar = findViewById(R.id.mainKissbar);
        this.rightHandSideButtonsWrapper = findViewById(R.id.rightHandSideButtonsWrapper);
        this.menuButton = findViewById(R.id.menuButton);
        this.searchEditText = findViewById(R.id.searchEditText);
        this.loaderSpinner = findViewById(R.id.loaderBar);
        this.leftHandSideButtonsWrapper = findViewById(R.id.leftHandSideButtonsWrapper);
        this.launcherButton = findViewById(R.id.launcherButton);
        this.whiteLauncherButton = findViewById(R.id.whiteLauncherButton);
        this.clearButton = findViewById(R.id.clearButton);

        /*
         * Initialize components behavior
         * Note that a lot of behaviors are also initialized through the forwarderManager.onCreate() call.
         * {@code initDataHandler} must be called after {@link MainActivity#displayLoader(boolean)} and after {@link MainActivity#mReceiver} is registered.
         * If {@code dataHandler} is already existing at this point this may result in undefined behaviour.
         */
        displayLoader(true);
        KissApplication.getApplication(this).initDataHandler();

        // Add touch listener for history popup to root view
        findViewById(android.R.id.content).setOnTouchListener(this);
        if (p3xLandscape()) {
            findViewById(R.id.externalFavoriteBar).setTranslationY(p3xDp(24));
        }

        // add history popup touch listener to empty view (prevents it from not working there)
        this.emptyListView.setOnTouchListener(this);

        // Create adapter for records
        this.adapter = new RecordAdapter(this, new ArrayList<>());
        this.list.setAdapter(this.adapter);

        this.list.setOnItemClickListener((parent, v, position, id) -> adapter.onClick(position, v));
        this.list.setP3xLongClick((pos, v) -> adapter.onLongClick(pos, v));
        this.list.setOnItemLongClickListener((parent, v, pos, id) -> {
            if (list.isP3xLongDone()) {
                return true;
            }
            adapter.onLongClick(pos, v);
            return true;
        });

        // Clear text content when touching the cross button
        clearButton.setOnClickListener(v -> clearSearchText());

        // Display menu
        menuButton.setOnClickListener(this::onMenuButtonClicked);

        // Display KISS menu
        launcherButton.setOnClickListener(this::onLauncherButtonClicked);
        whiteLauncherButton.setOnClickListener(this::onLauncherButtonClicked);

        // Display empty list view when having no results
        this.adapter.registerDataSetObserver(new DataSetObserver() {
            @Override
            public void onChanged() {
                super.onChanged();
                if (adapter.isEmpty()) {
                    // Display help text when no results available
                    listContainer.setVisibility(View.GONE);
                    emptyListView.setVisibility(View.VISIBLE);
                } else {
                    // Otherwise, display results
                    listContainer.setVisibility(View.VISIBLE);
                    emptyListView.setVisibility(View.GONE);
                }

                forwarderManager.onDataSetChanged();

            }
        });

        // Listen to changes
        searchEditText.addTextChangedListener(new TrimmingTextChangedListener(true, (changedText) -> {
            if (isViewingAllApps()) {
                displayKissBar(false, false);
            }
            updateSearchRecords(false, changedText);
        }));

        // Fixes bug when dropping onto a textEdit widget which can cause a NPE
        // This fix should be on ALL TextEdit Widgets !!!
        // See : https://stackoverflow.com/a/23483957
        searchEditText.setOnDragListener((v, event) -> true);

        // On validate, launch first record
        searchEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.R.id.closeButton) {
                if (mPopup != null) {
                    mPopup.dismiss();
                    return true;
                }
                hider.fixScroll();
                return false;
            }

            if (prefs.getBoolean("always-default-web-search-on-enter", false)) {
                SearchPojo pojo = SearchProvider.getDefaultSearch(v.getText().toString(), MainActivity.this, prefs);
                if (pojo != null) {
                    Result.fromPojo(MainActivity.this, pojo).fastLaunch(MainActivity.this, null);
                }
            } else {
                adapter.onClick(adapter.getCount() - 1, v);
            }

            return true;
        });

        registerForContextMenu(menuButton);

        // When scrolling down on the list,
        // Hide the keyboard.
        this.hider = new KeyboardScrollHider(this,
                this.list,
                this.findViewById(R.id.listEdgeEffect)
        );
        this.hider.start();

        // Enable/disable phone broadcast receiver
        IncomingCallHandler.setEnabled(this, prefs.getBoolean("enable-phone-history", false));

        // Hide the "X" after the text field, instead displaying the menu button
        displayClearOnInput();

        systemUiVisibilityHelper = new SystemUiVisibilityHelper(this, false);

        requestSearchFocusIfNeeded();

        /*
         * Defer everything else to the forwarders
         */
        forwarderManager.onCreate();

        if (p3xColdStart) {
            p3xColdStart = false;
            p3xBootKeyboard = true;
            p3xHeavyPending = true;
            searchEditText.post(this::showKeyboard);
            searchEditText.postDelayed(() -> {
                if (p3xHeavyPending) {
                    p3xHeavyPending = false;
                    p3xBootKeyboard = false;
                    p3xRunHeavyResume();
                }
            }, 600);
        }
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);

        MenuItem privateSpaceItem = menu.findItem(R.id.private_space);
        if (privateSpaceItem != null) {
            UserHandle privateUser = getPrivateUser();
            if (privateUser == null) {
                privateSpaceItem.setVisible(false);
            } else if (isPrivateSpaceUnlocked(privateUser)) {
                privateSpaceItem.setTitle(R.string.lock_private_space);
            } else {
                privateSpaceItem.setTitle(R.string.unlock_private_space);
            }
        }

        forwarderManager.onCreateContextMenu(menu);

        p3xShowMenu(menu);
        menu.clear(); // an empty context menu is never shown by the system
    }

    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        return onOptionsItemSelected(item);
    }

    @Override
    protected void onStart() {
        super.onStart();
        forwarderManager.onStart();
    }

    /**
     * Restart if required,
     * Hide the kissbar by default
     */
    protected void onResume() {
        if (prefs.getBoolean("require-layout-update", false)) {
            super.onResume();
            Log.i(TAG, "Restarting app after setting changes");
            // Restart current activity to refresh view, since some preferences
            // may require using a new UI
            prefs.edit().putBoolean("require-layout-update", false).apply();
            this.recreate();
            return;
        }

        dismissPopup();

        if (!p3xHeavyPending) {
            p3xRunHeavyResume();
        }

        forwarderManager.onResume();

        // Pasting shared text via intent-filter into kiss search bar
        Intent receivedIntent = getIntent();
        String receivedIntentAction = receivedIntent.getAction();
        String receivedIntentType = receivedIntent.getType();
        if (Intent.ACTION_SEND.equals(receivedIntentAction) && "text/plain".equals(receivedIntentType)) {
            hideKeyboard();
            String sharedText = receivedIntent.getStringExtra(Intent.EXTRA_TEXT);
            // making sure the shared text is not an empty string
            if (sharedText != null && !TextUtils.isEmpty(sharedText.trim())) {
                searchEditText.setText(sharedText);
            } else {
                Toast.makeText(this, R.string.shared_text_empty, Toast.LENGTH_SHORT).show();
            }
        }

        super.onResume();
    }


    @Override
    protected void onPause() {
        super.onPause();
        forwarderManager.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        forwarderManager.onStop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        onBackPressedCallback.remove();
        this.unregisterReceiver(this.mReceiver);
        forwarderManager.onDestroy();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);

        //Set the intent so KISS can tell when it was launched as an assistant
        setIntent(intent);

        // This is called when the user press Home again while already browsing MainActivity
        // onResume() will be called right after, hiding the kissbar if any.
        // http://developer.android.com/reference/android/app/Activity.html#onNewIntent(android.content.Intent)
        // Animation can't happen in this method, since the activity is not resumed yet, so they'll happen in the onResume()
        // https://github.com/Neamar/KISS/issues/569
        if (!TextUtils.isEmpty(searchEditText.getText())) {
            Log.i(TAG, "Clearing search field");
            clearSearchText();
        }

        // Hide kissbar when coming back to kiss
        if (isViewingAllApps()) {
            displayKissBar(false);
        }

        // Close the backButton context menu
        closeContextMenu();
    }

    public void clearSearchText() {
        searchEditText.setText("");
        searchEditText.setCursorVisible(false);
    }

    private void handleOnBackPressed() {
        if (mPopup != null) {
            mPopup.dismiss();
        } else if (isViewingAllApps()) {
            displayKissBar(false);
        } else if (!TextUtils.isEmpty(searchEditText.getText()) || isKissDefaultLauncher()) {
            // If no kissmenu, empty the search bar
            // (this will trigger a new event if the search bar was already empty)
            // (which means pressing back in minimalistic mode with history displayed
            // will hide history again)
            clearSearchText();
        } else {
            // close activity only when not default launcher and searchEditText is empty
            finish();
        }
    }

    @Override
    public boolean onKeyDown(int keycode, @NonNull KeyEvent e) {
        if (keycode == KeyEvent.KEYCODE_MENU) {
            // For devices with a physical menu button, we still want to display *our* contextual menu
            menuButton.showContextMenu();
            menuButton.performHapticFeedback(LONG_PRESS);
            return true;
        }
        if (!e.isSystem()) {
            searchEditText.requestFocus();
            searchEditText.dispatchKeyEvent(e);
        }
        return super.onKeyDown(keycode, e);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (forwarderManager.onOptionsItemSelected(item)) {
            return true;
        }

        int itemId = item.getItemId();
        if (itemId == R.id.p3x_other) {
            if (prefs.getStringSet("p3x-other", java.util.Collections.emptySet()).isEmpty()) {
                Toast.makeText(this, R.string.p3x_other_empty, Toast.LENGTH_LONG).show();
            } else {
                p3xOther = true;
                displayKissBar(true);
            }
            return true;
        } else if (itemId == R.id.settings) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
            return true;
        } else if (itemId == R.id.wallpaper) {
            hideKeyboard();
            Intent intent = new Intent(Intent.ACTION_SET_WALLPAPER);
            startActivity(Intent.createChooser(intent, getString(R.string.menu_wallpaper)));
            return true;
        } else if (itemId == R.id.preferences) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        } else if (itemId == R.id.private_space) {
            switchPrivateSpaceState();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);
        return true;
    }

    /**
     * Display menu, on short or long press.
     *
     * @param menuButton "kebab" menu (3 dots)
     */
    private void onMenuButtonClicked(View menuButton) {
        // When the kiss bar is displayed, the button can still be clicked in a few areas (due to favorite margin)
        // To fix this, we discard any click event occurring when the kissbar is displayed
        if (!isViewingSearchResults()) {
            return;
        }
        if (!forwarderManager.onMenuButtonClicked(menuButton)) {
            menuButton.showContextMenu();
            menuButton.performHapticFeedback(LONG_PRESS);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        forwarderManager.onActivityResult(requestCode, resultCode, data);
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        permissionManager.onRequestPermissionsResult(requestCode, permissions, grantResults);
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (p3xInBottomSection(event)) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                p3xBottomDownX = event.getRawX();
                p3xBottomDownY = event.getRawY();
                p3xBottomTap = true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                int slop = ViewConfiguration.get(this).getScaledTouchSlop();
                if (Math.abs(event.getRawX() - p3xBottomDownX) > slop || Math.abs(event.getRawY() - p3xBottomDownY) > slop) {
                    p3xBottomTap = false;
                }
            } else if (action == MotionEvent.ACTION_UP) {
                if (p3xBottomTap && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
                    showKeyboard();
                }
                p3xBottomTap = false;
            } else if (action == MotionEvent.ACTION_CANCEL) {
                p3xBottomTap = false;
            }
            return true;
        }
        if (forwarderManager.onTouch(view, event)) {
            return true;
        }

        if (view.getId() == searchEditText.getId() && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            searchEditText.performClick();
        }
        return true;
    }

    /**
     * Display KISS menu
     */
    private void onLauncherButtonClicked(View launcherButton) {
        // Display or hide the kiss bar, according to current view tag (showMenu / hideMenu).
        displayKissBar(launcherButton.getTag().equals("showMenu"));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            View v = getCurrentFocus();
            if (v instanceof SearchEditText) {
                SearchEditText edit = ((SearchEditText) v);
                Rect outR = new Rect();
                edit.getGlobalVisibleRect(outR);
                boolean isKeyboardOpen = !outR.contains((int) ev.getRawX(), (int) ev.getRawY());
                if (prefs.getBoolean("hide-keyboard", false) && isKeyboardOpen) {
                    edit.postDelayed(this::hideKeyboard, 100);
                } else {
                    edit.setCursorVisible(!isKeyboardOpen);
                }
            }
        }
        if (mPopup != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            dismissPopup();
            return true;
        }
        if (p3xSideClose(ev) || p3xHomeSwipe(ev)) {
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void displayClearOnInput() {
        Searcher.Type lastSearchType = SearchHandler.getInstance().getLastSearchType();
        if (!TextUtils.isEmpty(searchEditText.getText()) ||
                (isMinimalisticModeEnabled() && lastSearchType == Searcher.Type.HISTORY) ||
                (lastSearchType == Searcher.Type.TAGGED) ||
                (lastSearchType == Searcher.Type.UNTAGGED)) {
            clearButton.setVisibility(View.VISIBLE);
            menuButton.setVisibility(View.INVISIBLE);
        } else {
            clearButton.setVisibility(View.INVISIBLE);
            menuButton.setVisibility(View.VISIBLE);
        }
    }

    public void displayLoader(boolean display) {
        // prom3x: never show the loading spinner, the launcher button stays put
        launcherButton.animate().cancel();
        loaderSpinner.animate().cancel();
        loaderSpinner.setVisibility(View.GONE);
        launcherButton.setAlpha(1f);
        launcherButton.setVisibility(View.VISIBLE);
    }

    private UserHandle getPrivateUser() {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            final LauncherApps launcher = ContextCompat.getSystemService(this, LauncherApps.class);
            assert launcher != null;

            List<UserHandle> users = launcher.getProfiles();

            for (UserHandle user : users) {
                if (PackageManagerUtils.isPrivateProfile(launcher, user)) {
                    return user;
                }
            }
        }
        return null;
    }

    private boolean isPrivateSpaceUnlocked(UserHandle privateUser) {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            final UserManager manager = ContextCompat.getSystemService(this, UserManager.class);
            return !manager.isQuietModeEnabled(privateUser);
        }
        return false;
    }

    private void switchPrivateSpaceState() {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            UserHandle user = getPrivateUser();
            if (user != null) {
                final UserManager manager = ContextCompat.getSystemService(this, UserManager.class);
                manager.requestQuietModeEnabled(!manager.isQuietModeEnabled(user), user);
            }
        }
    }

    private void onFavoriteChange() {
        forwarderManager.onFavoriteChange();
    }

    public void displayKissBar(boolean display) {
        this.displayKissBar(display, true);
    }

    protected void displayKissBar(boolean display, boolean clearSearchText) {
        dismissPopup();
        // get the center for the clipping circle
        ViewGroup launcherButtonWrapper = (ViewGroup) launcherButton.getParent();
        int cx = (launcherButtonWrapper.getLeft() + launcherButtonWrapper.getRight()) / 2;
        int cy = (launcherButtonWrapper.getTop() + launcherButtonWrapper.getBottom()) / 2;

        // get the final radius for the clipping circle
        int finalRadius = Math.max(kissBar.getWidth(), kissBar.getHeight());

        if (display) {
            // Display the app list
            if (!TextUtils.isEmpty(searchEditText.getText())) {
                clearSearchText();
            }
            cancelSearch();

            // Needs to be done after setting the text content to empty
            isDisplayingKissBar = true;

            updateSearchRecords(false, searchEditText.getText().toString());

            // prom3x: no kiss bar, no search bar, no circle while the app list is open.
            // The list takes the whole screen (search lives on the home screen).
            View p3xSearchLayout = findViewById(R.id.searchEditLayout);
            View p3xFavBar = findViewById(R.id.externalFavoriteBar);
            if (!p3xBarsHidden) {
                p3xSearchVisibility = p3xSearchLayout.getVisibility();
                p3xFavVisibility = p3xFavBar.getVisibility();
                p3xBarsHidden = true;
            }
            p3xSearchLayout.setVisibility(View.GONE);
            p3xFavBar.setVisibility(View.GONE);
            findViewById(R.id.fadeTop).setVisibility(View.VISIBLE);
            findViewById(R.id.fadeBottom).setVisibility(View.VISIBLE);

            p3xFullScreenList(true);

            // No alphabet scrollbar
            list.setFastScrollEnabled(false);
        } else {
            boolean p3xWasOpen = isDisplayingKissBar;
            isDisplayingKissBar = false;
            p3xOther = false;
            if (p3xWasOpen) {
                p3xFullScreenList(false);
            }
            findViewById(R.id.fadeTop).setVisibility(View.GONE);
            findViewById(R.id.fadeBottom).setVisibility(View.GONE);
            if (p3xBarsHidden) {
                findViewById(R.id.searchEditLayout).setVisibility(p3xSearchVisibility);
                findViewById(R.id.externalFavoriteBar).setVisibility(p3xFavVisibility);
                p3xBarsHidden = false;
            }
            // prom3x: instant hide, no animation
            kissBar.setVisibility(View.GONE);

            if (clearSearchText) {
                clearSearchText();
            }

            // Do not display the alphabetical scrollbar (#926)
            // They only make sense when displaying apps alphabetically, not for searching
            list.setFastScrollEnabled(false);

            // prom3x: drop the app rows now, before the home screen is drawn
            if (p3xWasOpen) {
                updateSearchRecords(false, searchEditText.getText().toString());
            }
        }

        forwarderManager.onDisplayKissBar(display);
    }

    private static boolean p3xColdStart = true;
    public boolean p3xBootKeyboard = false;
    private boolean p3xHeavyPending = false;
    private int p3xLeft, p3xRight, p3xBottom;
    private int p3xListOverScroll = -1;
    /** True while the list shows only the "other profile apps" */
    public boolean p3xOther = false;
    private float p3xDownX, p3xDownY;
    private boolean p3xTracking, p3xSwiped;

    private boolean p3xLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private int p3xDp(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    public boolean p3xOnHome() {
        return !isViewingAllApps() && (adapter == null || adapter.isEmpty());
    }

    private boolean p3xInside(View v, MotionEvent ev) {
        Rect r = new Rect();
        return v.isShown() && v.getGlobalVisibleRect(r) && r.contains((int) ev.getRawX(), (int) ev.getRawY());
    }

    private boolean p3xSideTap;
    private float p3xBottomDownX, p3xBottomDownY;
    private boolean p3xBottomTap;

    private boolean p3xInBottomSection(MotionEvent ev) {
        if (isViewingAllApps()) return false;
        int[] loc = new int[2];
        int top = Integer.MAX_VALUE;
        View fav = favoritesBar;
        View search = findViewById(R.id.searchEditLayout);
        if (fav != null && fav.isShown()) {
            fav.getLocationOnScreen(loc);
            top = Math.min(top, loc[1]);
        }
        if (search != null && search.isShown()) {
            search.getLocationOnScreen(loc);
            top = Math.min(top, loc[1]);
        }
        if (top == Integer.MAX_VALUE) return false;
        top -= p3xDp(16);
        return ev.getRawY() >= top;
    }

    private int p3xMenuIconRes(int id) {
        if (id == R.id.preferences) return android.R.drawable.ic_menu_preferences;
        if (id == R.id.p3x_other) return android.R.drawable.ic_menu_myplaces;
        if (id == R.id.add_widget) return android.R.drawable.ic_menu_add;
        if (id == R.id.settings) return android.R.drawable.ic_menu_manage;
        if (id == R.id.private_space) return android.R.drawable.ic_lock_lock;
        return android.R.drawable.ic_menu_more;
    }

    private void p3xShowMenu(Menu menu) {
        java.util.ArrayList<MenuItem> p3xItems = new java.util.ArrayList<>();
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            if (!item.isVisible() || item.getItemId() == R.id.wallpaper) continue;
            p3xItems.add(item);
        }
        if (p3xItems.isEmpty()) return;

        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);

        android.widget.FrameLayout outer = new android.widget.FrameLayout(this);
        int margin = p3xDp(12);
        outer.setPadding(margin, margin, margin, margin);

        android.widget.FrameLayout circle = new android.widget.FrameLayout(this);
        int size = p3xDp(p3xItems.size() > 4 ? 236 : 210);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(0xFF000000);
        bg.setStroke(p3xDp(1), 0xFF333333);
        circle.setBackground(bg);

        android.widget.LinearLayout cols = new android.widget.LinearLayout(this);
        cols.setOrientation(android.widget.LinearLayout.VERTICAL);
        cols.setGravity(android.view.Gravity.CENTER);
        int cell = p3xDp(p3xItems.size() > 4 ? 54 : 62);
        int gap = p3xDp(p3xItems.size() > 4 ? 3 : 5);
        android.widget.LinearLayout row = null;
        for (int i = 0; i < p3xItems.size(); i++) {
            if (i % 2 == 0) {
                row = new android.widget.LinearLayout(this);
                row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER);
                cols.addView(row);
            }
            final MenuItem item = p3xItems.get(i);
            ImageView iv = new ImageView(this);
            android.graphics.drawable.Drawable d = item.getIcon();
            if (d != null) {
                iv.setImageDrawable(d);
            } else {
                iv.setImageResource(p3xMenuIconRes(item.getItemId()));
            }
            iv.setColorFilter(0xFFFFFFFF);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int p = p3xDp(10);
            iv.setPadding(p, p, p, p);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(cell, cell);
            lp.setMargins(gap, gap, gap, gap);
            iv.setLayoutParams(lp);
            iv.setContentDescription(item.getTitle());
            iv.setOnClickListener(v -> {
                dialog.dismiss();
                onOptionsItemSelected(item);
            });
            row.addView(iv);
        }
        android.widget.FrameLayout.LayoutParams colsLp = new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER);
        circle.addView(cols, colsLp);
        outer.addView(circle, new android.widget.FrameLayout.LayoutParams(size, size));
        dialog.setContentView(outer);

        android.view.Window window = dialog.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(0);
        window.setGravity(android.view.Gravity.BOTTOM | android.view.Gravity.END);
        dialog.show();
        window.setLayout(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        if (systemUiVisibilityHelper != null) {
            systemUiVisibilityHelper.copyVisibility(window.getDecorView());
        }
    }

    private boolean p3xSideClose(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            p3xSideTap = mPopup == null && isViewingAllApps()
                    && ev.getX() > getWindow().getDecorView().getWidth() * 0.75f;
            p3xDownX = ev.getX();
            p3xDownY = ev.getY();
        } else if (p3xSideTap) {
            int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
            if (ev.getPointerCount() > 1 || Math.abs(ev.getX() - p3xDownX) > slop || Math.abs(ev.getY() - p3xDownY) > slop) {
                p3xSideTap = false;
            } else if (action == MotionEvent.ACTION_UP
                    && ev.getEventTime() - ev.getDownTime() < android.view.ViewConfiguration.getLongPressTimeout()) {
                p3xSideTap = false;
                MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
                displayKissBar(false);
                return true;
            }
        }
        return false;
    }

    // prom3x: home swipes are read before any widget or view can swallow them
    private boolean p3xHomeSwipe(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            p3xSwiped = false;
            p3xDownX = ev.getX();
            p3xDownY = ev.getY();
            p3xTracking = p3xOnHome() && !p3xInBottomSection(ev);
            return false;
        }
        if (p3xSwiped) {
            return true;
        }
        if (!p3xTracking || ev.getPointerCount() > 1) {
            p3xTracking = false;
            return false;
        }
        if (action != MotionEvent.ACTION_MOVE) {
            return false;
        }
        float dx = ev.getX() - p3xDownX;
        float dy = ev.getY() - p3xDownY;
        float threshold = p3xDp(16);
        String key = null;
        if (Math.abs(dy) > threshold && Math.abs(dy) > Math.abs(dx) * 1.5f) {
            key = dy > 0 ? "gesture-down" : "gesture-up";
        } else if (Math.abs(dx) > threshold && Math.abs(dx) > Math.abs(dy) * 1.5f) {
            key = dx > 0 ? "gesture-right" : "gesture-left";
        }
        if (key == null) {
            return false;
        }
        p3xSwiped = true;
        MotionEvent cancel = MotionEvent.obtain(ev);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
        forwarderManager.p3xSwipe(key);
        return true;
    }

    // prom3x: library goes edge to edge (rows stay put), fades scale with the screen height
    private void p3xFullScreenList(boolean full) {
        View result = findViewById(R.id.resultLayout);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) result.getLayoutParams();
        if (full) {
            if (lp.leftMargin != 0 || lp.bottomMargin != 0) {
                p3xLeft = lp.leftMargin;
                p3xRight = lp.rightMargin;
                p3xBottom = lp.bottomMargin;
            }
            lp.setMargins(0, lp.topMargin, 0, 0);
            lp.setMarginStart(0);
            lp.setMarginEnd(0);
            int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.18f);
            int p3xTop = getResources().getDisplayMetrics().heightPixels / 2;
            if (p3xListOverScroll < 0) {
                p3xListOverScroll = list.getOverScrollMode();
            }
            list.setOverScrollMode(View.OVER_SCROLL_NEVER);
            list.setClipToPadding(false);
            list.setPadding((p3xLandscape() ? p3xDp(32) : 0), p3xTop, p3xRight, height / 4);
            for (int id : new int[]{R.id.fadeTop, R.id.fadeBottom}) {
                View fade = findViewById(id);
                fade.getLayoutParams().height = height;
                fade.requestLayout();
            }
        } else {
            lp.setMargins(p3xLeft, lp.topMargin, p3xRight, p3xBottom);
            lp.setMarginStart(p3xLeft);
            lp.setMarginEnd(p3xRight);
            list.setPadding(0, 0, 0, 0);
            if (p3xListOverScroll >= 0) {
                list.setOverScrollMode(p3xListOverScroll);
            }
        }
        result.setLayoutParams(lp);
    }

    public void updateSearchRecords() {
        updateSearchRecords(true, searchEditText.getText().toString());
    }

    /**
     * This function gets called on query changes.
     * It will ask all the providers for data
     * This function is not called for non search-related changes! Have a look at onDataSetChanged() if that's what you're looking for :)
     *
     * @param isRefresh whether the query is refreshing the existing result, or is a completely new query
     * @param query     the query on which to search
     */
    protected void updateSearchRecords(boolean isRefresh, String query) {
        cancelSearch();
        dismissPopup();

        if (isRefresh) {
            // Refreshing (for instance app installed or uninstalled in the background, profile unlocked, ...)
            search(Searcher.Type.APPLICATION, query, true);
            return;
        }

        forwarderManager.updateSearchRecords(query);

        if (TextUtils.isEmpty(query)) {
            systemUiVisibilityHelper.resetScroll();
            displayClearOnInput();
        } else {
            search(Searcher.Type.QUERY, query, false);
        }
    }

    public void search(@NonNull Searcher.Type type, String query, boolean isRefresh) {
        SearchHandler.getInstance().search(type, this, query, isRefresh);
        displayClearOnInput();
    }

    private void cancelSearch() {
        SearchHandler.getInstance().cancelSearch();
    }

    /**
     * transcriptMode on the listView decides when to scroll back to the first item.
     * The value we have by default, TRANSCRIPT_MODE_ALWAYS_SCROLL, means that on every new search,
     * (actually, on any change to the listview's adapter items)
     * scroll is reset to the bottom, which makes sense as we want the most relevant search results
     * to be visible first (searching for "ab" after "a" should reset the scroll).
     * However, when updating an existing result set (for instance to remove a record, add a tag,
     * etc.), we don't want the scroll to be reset. When this happens, we temporarily disable
     * the scroll mode.
     * However, we need to be careful here: the PullView system we use actually relies on
     * TRANSCRIPT_MODE_ALWAYS_SCROLL being active. So we add a new message in the queue to change
     * back the transcript mode once we've rendered the change.
     * <p>
     * (why is PullView dependent on this? When you show the keyboard, no event is being dispatched
     * to our application, but if we don't reset the scroll when the keyboard appears then you
     * could be looking at an element that isn't the latest one as you start scrolling down
     * [which will hide the keyboard] and start a very ugly animation revealing items currently
     * hidden. Fairly easy to test, remove the transcript mode from the XML and the .post() here,
     * then scroll in your history, display the keyboard and scroll again on your history)
     */
    @Override
    public void temporarilyDisableTranscriptMode() {
        updateTranscriptMode(AbsListView.TRANSCRIPT_MODE_DISABLED);
        // Add a message to be processed after all current messages, to reset transcript mode to default
        list.post(() -> updateTranscriptMode(AbsListView.TRANSCRIPT_MODE_ALWAYS_SCROLL));
    }

    /**
     * Force  set transcript mode.
     * Be careful when using this, it's almost always better to use temporarilyDisableTranscriptMode()
     * unless you need to deal with the keyboard appearing for something else than a search.
     * Always make sure you call this function twice, once to disable, and once to re-enable
     *
     * @param transcriptMode new transcript mode to set on the list
     */
    @Override
    public void updateTranscriptMode(int transcriptMode) {
        list.setTranscriptMode(transcriptMode);
    }

    /**
     * Call this function when we're leaving the activity after clicking a search result
     * to clear the search list.
     * We can't use onPause(), since it may be called for a configuration change
     */
    @Override
    public void launchOccurred() {
        // We selected an item on the list,
        // now we can cleanup the filter:
        if (!TextUtils.isEmpty(searchEditText.getText())) {
            clearSearchText();
            displayClearOnInput();
            hideKeyboard();
        } else if (isViewingAllApps()) {
            displayKissBar(false);
        }
    }

    public void registerPopup(ListPopup popup) {
        if (mPopup == popup)
            return;
        dismissPopup();
        mPopup = popup;
        popup.setVisibilityHelper(systemUiVisibilityHelper);
        popup.setOnDismissListener(() -> MainActivity.this.mPopup = null);
        hider.fixScroll();
    }

    @Override
    public void showDialog(DialogFragment dialog) {
        final View resultLayout = findViewById(R.id.resultLayout);
        if (dialog instanceof CustomIconDialog) {
            // We assume the mResultLayout was visible
            resultLayout.setVisibility(View.GONE);
            ((CustomIconDialog) dialog).setOnDismissListener(dlg -> {
                resultLayout.setVisibility(View.VISIBLE);
                // force icon reload by searching again; is there any better way?
                updateSearchRecords();
            });
        }
        dialog.show(getSupportFragmentManager(), "dialog");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        systemUiVisibilityHelper.onWindowFocusChanged(hasFocus);
        if (showKeyboardOnFocus != null) {
            if (showKeyboardOnFocus) {
                showKeyboard();
            } else {
                hideKeyboard();
            }
        }

        if (hasFocus) {
            requestSearchFocusIfNeeded();
            if (p3xHeavyPending) {
                p3xHeavyPending = false;
                p3xBootKeyboard = false;
                searchEditText.post(this::p3xRunHeavyResume);
            }
        }
    }

    private void p3xRunHeavyResume() {
        if (KissApplication.getApplication(this).getDataHandler().isAllProvidersLoaded()) {
            displayLoader(false);
            onFavoriteChange();
        }
        if (isViewingAllApps()) {
            displayKissBar(false);
        } else {
            updateSearchRecords(false, searchEditText.getText().toString());
        }
    }


    private void requestSearchFocusIfNeeded() {
        int keyboard = getResources().getConfiguration().keyboard;
        if (keyboard == Configuration.KEYBOARD_QWERTY
                || keyboard == Configuration.KEYBOARD_12KEY) {
            searchEditText.requestFocus();
        }
    }

    /**
     * Focus {@link #searchEditText} and show keyboard
     * <p>
     * Uses {@link WindowCompat} instead of {@link InputMethodManager} here
     * For details see <a href="https://developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility#ShowReliably">online docu</a>.
     */
    public void showKeyboard() {
        if (!hasWindowFocus()) {
            showKeyboardOnFocus = true;
            return;
        }
        showKeyboardOnFocus = null;

        if (searchEditText.requestFocus()) {
            searchEditText.setCursorVisible(true);
            WindowCompat.getInsetsController(getWindow(), searchEditText).show(WindowInsetsCompat.Type.ime());
            showHistoryWithKeyboard(true);
        }
    }

    @Override
    public void hideKeyboard() {
        showKeyboardOnFocus = null;

        // Check if no view has focus:
        View view = this.getCurrentFocus();
        if (view != null) {
            InputMethodManager inputManager = ContextCompat.getSystemService(this, InputMethodManager.class);
            //noinspection ConstantConditions
            inputManager.hideSoftInputFromWindow(view.getWindowToken(), InputMethodManager.HIDE_NOT_ALWAYS);
        }

        dismissPopup();

        if (view == searchEditText) {
            searchEditText.setCursorVisible(false);
            searchEditText.clearFocus();
        }
    }

    @Override
    public void applyScrollSystemUi() {
        systemUiVisibilityHelper.applyScrollSystemUi();
    }

    /**
     * Check if history / search or app list is visible
     *
     * @return true of history, false on app list
     */
    public boolean isViewingSearchResults() {
        return !isDisplayingKissBar;
    }

    public boolean isViewingAllApps() {
        return isDisplayingKissBar;
    }

    public void beforeListChange() {
        list.prepareChangeAnim();
    }

    public void afterListChange() {
        list.animateChange();
    }

    public void dismissPopup() {
        if (mPopup != null) {
            mPopup.dismiss();
        }
    }

    public void showMatchingTags(String tag) {
        search(Searcher.Type.TAGGED, tag, false);
    }

    public void showUntagged() {
        search(Searcher.Type.UNTAGGED, null, false);
    }

    public void showHistory() {
        search(Searcher.Type.HISTORY, null, false);
    }

    public boolean isKissDefaultLauncher() {
        String homePackage;
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            PackageManager pm = getPackageManager();
            final ResolveInfo mInfo = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            homePackage = mInfo.activityInfo.packageName;
        } catch (Exception e) {
            homePackage = "unknown";
        }

        return homePackage.equals(this.getPackageName());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        forwarderManager.onConfigurationChanged(newConfig);
        recreate();
        Log.d(TAG, "onConfigurationChanged, uiMode = " + (newConfig.uiMode & UI_MODE_NIGHT_MASK));
    }

    public void setFavoritesBarVisible(boolean isVisible) {
        if (isVisible && (favoritesBar.getAdapter() == null || favoritesBar.getAdapter().getItemCount() > 0)) {
            favoritesBar.setVisibility(View.VISIBLE);
        } else {
            favoritesBar.setVisibility(View.GONE);
        }
    }

    public void onKeyboardVisibilityChanged(boolean keyboardIsVisible) {
        systemUiVisibilityHelper.onKeyboardVisibilityChanged(keyboardIsVisible);
        showHistoryWithKeyboard(keyboardIsVisible);
    }

    private void showHistoryWithKeyboard(boolean keyboardIsVisible) {
        if (isMinimalisticModeEnabled() && prefs.getBoolean("history-onkeyboard", false) &&
                isViewingSearchResults() && TextUtils.isEmpty(searchEditText.getText())) {
            if (keyboardIsVisible) {
                if (adapter == null || adapter.isEmpty()) {
                    showHistory();
                }
            } else {
                // we never want this triggered because the keyboard scroller did it
                if (adapter != null && !adapter.isEmpty() && !hider.isScrolled()) {
                    // reset edittext (hide history)
                    clearSearchText();
                }
            }
        }
    }

    private boolean isMinimalisticModeEnabled() {
        return prefs.getBoolean("history-hide", false);
    }
}
