package com.mapnote.app;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputType;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.security.GeneralSecurityException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.mapnote.app.JournalStore.Attachment;
import static com.mapnote.app.JournalStore.Note;
import static com.mapnote.app.MainActivity.*;
import static com.mapnote.app.SocialStore.Entry;
import static com.mapnote.app.SocialStore.Match;
import static com.mapnote.app.SocialStore.Message;
import static com.mapnote.app.SocialStore.User;

final class SocialPages {
    private final MainActivity app;
    private final SocialStore social;
    private final String viewer;

    SocialPages(MainActivity app, SocialStore social, String viewer) {
        this.app = app;
        this.social = social;
        this.viewer = viewer;
    }

    void profile(String id, Runnable back) {
        profile(id, back, -1);
    }

    boolean canOpenNote(Bundle source) {
        String author = source.getString("id");
        return social.hasUser(author) && social.entry(viewer, author, source.getString("note")) != null;
    }

    boolean restore(Bundle source, Runnable back) {
        String id = source.getString("id");
        Runnable ownProfile = () -> profile(viewer, app::showHome);
        switch (source.getString("kind", "")) {
            case "plaza":
                plaza(source.getInt("tab"), source.getBoolean("visited"));
                break;
            case "profile":
                if (!social.hasUser(id)) return false;
                profile(id, back, source.getInt("collection", -1));
                break;
            case "note":
                if (!canOpenNote(source)) return false;
                noteDetail(id, source.getString("note"), source.getBundle("parent"));
                break;
            case "inbox": inbox(); break;
            case "chat":
                if (!social.hasUser(id) || (!social.friends(viewer, id) && social.latest(viewer, id) == 0)) {
                    return false;
                }
                chat(id, back, source.getBundle("parent"), source.getString("draft", ""));
                break;
            case "directory": directory(back, source.getString("query", "")); break;
            case "accounts": accounts(ownProfile); break;
            case "credentials": credentials(source.getBoolean("register"), () -> accounts(ownProfile)); break;
            case "friends": friendFootprints(app::showHome); break;
            case "relations":
                if (!social.hasUser(id)) return false;
                relationshipList(id, source.getBoolean("followers"), app::showHome);
                break;
            case "editProfile": editProfile(social.user(viewer), app::showHome); break;
            default: return false;
        }
        return true;
    }

    void collections() {
        profile(viewer, app::showHome, 0);
    }

    private void profile(String id, Runnable back, int collection) {
        Bundle previous = app.currentScreen();
        User profile = social.user(id);
        boolean own = id.equals(viewer);
        boolean admin = SocialStore.ADMIN.equals(id);
        LinearLayout section = app.column();
        section.setTag(collection);
        Runnable refresh = () -> profile(id, back, (Integer) section.getTag());
        LinearLayout body = app.openPage(own ? "个人资料" : "用户主页", "返回", back, null);
        Bundle profileState = app.remember("profile", id);
        switch (previous.getString("kind", "")) {
            case "plaza":
            case "directory":
            case "relations":
                profileState.putBundle("parent", previous);
                break;
            case "profile":
                profileState.putBundle("parent", previous.getBundle("parent"));
                break;
        }
        LinearLayout card = app.card();
        card.setBackground(app.shape(PALE, 18, BORDER));
        app.pad(card, 16, 18, 16, 14);
        LinearLayout identity = app.row();
        View photo = avatar(identity, profile, 64);
        if (own) {
            photo.setContentDescription("更换头像");
            photo.setFocusable(true);
            photo.setOnClickListener(view -> app.pickAvatar(refresh));
        }
        app.addGap(identity, 13);
        LinearLayout nameLine = app.row();
        TextView name = app.text(profile.name, 26, INK, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameLine.addView(name, new LinearLayout.LayoutParams(-2, -2, 1));
        if (own) {
            nameLine.addView(app.icon(MapIcon.Symbol.DOWN, "切换账号", PALE, ACCENT, () -> accounts(refresh)));
        }
        identity.addView(nameLine, -2, -2);
        card.addView(identity);
        if (!profile.bio.isEmpty()) {
            app.space(card, 12);
            card.addView(app.text(profile.bio, 14, MUTED, false));
        }
        app.space(card, 14);
        if (!admin) {
            card.addView(profileStats(id, back));
            app.space(card, 10);
        }
        if (own && !admin) {
            LinearLayout actions = app.row();
            actions.addView(app.action("好友足迹", ACCENT, WHITE, () -> friendFootprints(back)), app.weighted());
            app.addGap(actions, 8);
            actions.addView(app.action("编辑资料", WHITE, ACCENT, () -> editProfile(profile, back)), app.weighted());
            card.addView(actions);
        }
        if (own) {
            app.space(card, 5);
            LinearLayout actions = app.row();
            actions.addView(app.flatAction(admin ? "地图服务管理" : "地图设置", ACCENT,
                    () -> app.showSettings(refresh)), app.weighted());
            actions.addView(app.flatAction("使用帮助", ACCENT, () -> app.showHelp(refresh)), app.weighted());
            card.addView(actions);
        } else {
            boolean friends = social.friends(viewer, id);
            String state = friends ? "好友" : social.follows(viewer, id) ? "已关注" : "关注";
            card.addView(app.action(state, state.equals("关注") ? ACCENT : WHITE,
                    state.equals("关注") ? WHITE : ACCENT, () -> {
                        if (social.follows(viewer, id)) {
                            new android.app.AlertDialog.Builder(app).setTitle("取消关注 " + profile.name + "？")
                                    .setNegativeButton("取消", null).setPositiveButton("取消关注", (dialog, which) -> {
                                        social.follow(viewer, id);
                                        profile(id, back);
                                    }).show();
                        } else {
                            social.follow(viewer, id);
                            profile(id, back);
                        }
                    }));
            if (friends) {
                app.space(card, 6);
                LinearLayout actions = app.row();
                actions.addView(app.action("查看足迹", WHITE, ACCENT,
                        () -> app.showFootprint(id, false, () -> profile(id, back))), app.weighted());
                app.addGap(actions, 8);
                actions.addView(app.action("发消息", WHITE, ACCENT, () -> chat(id, () -> profile(id, back))), app.weighted());
                card.addView(actions);
            } else {
                app.space(card, 6);
                card.addView(app.text("互相关注后可发消息、查看好友足迹", 13, MUTED, false));
            }
        }
        body.addView(card);
        if (admin) return;
        app.space(body, 16);
        body.addView(section);
        profileContent(section, id, back, collection);
    }

    private void profileContent(LinearLayout section, String id, Runnable back, int collection) {
        app.remember("profile", id).putInt("collection", collection);
        section.removeAllViews();
        section.setTag(collection);
        Runnable refresh = () -> profile(id, back, collection);
        if (id.equals(viewer)) {
            section.addView(app.tabs(new String[]{"地点笔记", "收藏"}, collection < 0 ? 0 : 1,
                    tab -> profileContent(section, id, back, tab == 0 ? -1 : 0)));
        } else {
            section.addView(app.text("地点笔记", 18, INK, true));
        }
        app.space(section, 10);
        if (collection >= 0) {
            section.addView(app.tabs(new String[]{"想去", "去过", "笔记"}, collection,
                    tab -> profileContent(section, id, back, tab)));
            app.space(section, 10);
            app.collectionContent(section, collection, refresh);
        } else {
            noteFeed(section, social.entries(viewer, id), "暂无笔记", refresh);
        }
    }

    private LinearLayout profileStats(String id, Runnable back) {
        LinearLayout stats = app.row();
        int following = social.following(id).size();
        int followers = social.followers(id).size();
        stats.addView(profileStat(following, "关注", () -> relationshipList(id, false, back)), app.weighted());
        stats.addView(profileStat(followers, "粉丝", () -> relationshipList(id, true, back)), app.weighted());
        stats.addView(profileStat(social.receivedLikes(id), "获赞", null), app.weighted());
        return stats;
    }

    private TextView profileStat(int count, String label, Runnable open) {
        String number = String.valueOf(count);
        String value = number + "\n" + label;
        TextView stat = open == null ? app.text(value, 13, INK, true) : app.flatAction(value, INK, open);
        android.text.SpannableString display = new android.text.SpannableString(value);
        display.setSpan(new android.text.style.RelativeSizeSpan(1.5f), 0, number.length(), 0);
        stat.setText(display);
        stat.setGravity(Gravity.CENTER);
        stat.setContentDescription(label + " " + count + (open == null ? "" : "，查看列表"));
        return stat;
    }

    private void relationshipList(String id, boolean followers, Runnable back) {
        List<User> accounts = followers ? social.followers(id) : social.following(id);
        String title = (followers ? "粉丝" : "关注") + " · " + accounts.size();
        LinearLayout body = app.openPage(title, "主页", () -> profile(id, back), null);
        app.remember("relations", id).putBoolean("followers", followers);
        if (accounts.isEmpty()) {
            app.emptyState(body, followers ? "暂无粉丝" : "暂无关注");
            return;
        }
        Runnable reopen = () -> relationshipList(id, followers, back);
        for (User account : accounts) {
            userCard(body, account, account.bio, () -> profile(account.id, reopen));
        }
    }

    private void friendFootprints(Runnable back) {
        Runnable reopen = () -> friendFootprints(back);
        LinearLayout body = app.openPage("好友足迹", "资料", () -> profile(viewer, back), null);
        app.remember("friends", viewer);
        List<Match> friends = social.friendFootprints(viewer);
        if (friends.isEmpty()) {
            app.emptyState(body, "暂无好友");
            app.space(body, 8);
            body.addView(app.action("找用户", PALE, ACCENT, () -> directory(reopen)));
            return;
        }
        for (Match friend : friends) {
            String summary = friend.percent < 0 ? "暂无足迹"
                    : "亲密度 " + friend.percent + "% · 共同去过 " + friend.shared + " 处";
            userCard(body, friend.user, summary, () -> app.showFootprint(friend.user.id, true, reopen));
        }
    }

    private View avatar(LinearLayout row, User user, int size) {
        View icon = avatarView(user, size);
        row.addView(icon, new LinearLayout.LayoutParams(app.dp(size), app.dp(size)));
        return icon;
    }

    private View avatarView(User user, int size) {
        Bitmap bitmap = user.avatar.isEmpty() ? null : app.thumbnail(new Attachment(user.avatar, false));
        View icon;
        if (bitmap == null) {
            String initial = user.name.isEmpty() ? "·" : user.name.substring(0, user.name.offsetByCodePoints(0, 1));
            TextView name = app.text(initial, size / 2, ACCENT, true);
            name.setGravity(Gravity.CENTER);
            name.setBackground(app.shape(WHITE, size / 2, BORDER));
            icon = name;
        } else {
            ImageView photo = new ImageView(app);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            photo.setBackground(app.shape(PALE, size / 2, 0));
            photo.setClipToOutline(true);
            photo.setImageBitmap(bitmap);
            icon = photo;
        }
        return icon;
    }

    private void editProfile(User user, Runnable back) {
        LinearLayout form = app.column();
        EditText name = app.input("昵称", user.name, true);
        EditText bio = app.input("个人简介", user.bio, false);
        form.addView(app.text("昵称", 15, INK, true));
        form.addView(name);
        app.space(form, 8);
        form.addView(app.text("个人简介", 15, INK, true));
        form.addView(bio);
        CheckBox matching = new CheckBox(app);
        matching.setText("参与找搭子匹配");
        matching.setChecked(user.matching);
        form.addView(matching);
        app.formPage("编辑资料", "资料", () -> profile(viewer, back), form, "保存", () -> {
            String updatedName = name.getText().toString().trim();
            String updatedBio = bio.getText().toString().trim();
            if (updatedName.isEmpty() || updatedName.length() > 32) { name.setError("昵称需为 1–32 个字符"); return; }
            if (updatedBio.length() > 200) { bio.setError("简介最多 200 个字符"); return; }
            social.updateProfile(viewer, updatedName, updatedBio, social.user(viewer).avatar, matching.isChecked());
            profile(viewer, back);
        });
        app.remember("editProfile", viewer);
    }

    private void accounts(Runnable back) {
        Runnable reopen = () -> accounts(back);
        LinearLayout body = app.openPage("账号", "资料", back, null);
        app.remember("accounts", viewer);
        LinearLayout actions = app.row();
        actions.addView(app.action("登录", ACCENT, WHITE, () -> credentials(false, reopen)), app.weighted());
        app.addGap(actions, 8);
        actions.addView(app.flatAction("注册本地账号", ACCENT, () -> credentials(true, reopen)), app.weighted());
        body.addView(actions);
        app.space(body, 16);
        body.addView(app.text("示例账号", 18, INK, true));
        app.space(body, 8);
        for (User user : social.sampleUsers()) {
            userCard(body, user, user.id.equals(viewer) ? "当前账号" : "",
                    user.id.equals(viewer) ? back : () -> app.switchAccount(user.id));
        }
        app.divider(body);
        app.space(body, 8);
        User admin = social.user(SocialStore.ADMIN);
        userCard(body, admin, admin.id.equals(viewer) ? "当前账号" : "",
                admin.id.equals(viewer) ? back : () -> app.switchAccount(admin.id));
    }

    private void credentials(boolean register, Runnable back) {
        LinearLayout form = app.column();
        EditText handle = app.input("账号名", "", true);
        EditText password = app.input(register ? "至少 8 个字符" : "输入密码", "", true);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(app.text("账号名", 15, INK, true));
        form.addView(handle);
        app.space(form, 8);
        form.addView(app.text("密码", 15, INK, true));
        form.addView(password);
        app.formPage(register ? "注册本地账号" : "登录本地账号", "账号", back,
                form, register ? "注册" : "登录", () -> {
            String username = handle.getText().toString().trim();
            String secret = password.getText().toString();
            if (username.length() < 2 || username.length() > 32) { handle.setError("账号名需为 2–32 个字符"); return; }
            if (secret.length() < 8 || secret.length() > 128) { password.setError("密码需为 8–128 个字符"); return; }
            try {
                String account = register ? social.createAccount(username, secret) : social.signIn(username, secret);
                if (account == null) { handle.setError(register ? "该账号名已使用" : "账号或密码错误"); return; }
                app.switchAccount(account);
            } catch (GeneralSecurityException error) {
                app.toast("无法验证账号，请重试。");
            }
        });
        // Reopen the form without putting the password into saved instance state.
        app.remember("credentials", null).putBoolean("register", register);
    }

    void plaza(int tab, boolean visited) {
        LinearLayout filters = app.tabs(new String[]{"推荐", "关注", "找搭子"}, tab, target -> plaza(target, visited));
        LinearLayout body = app.openPage("广场", "地图", app::showHome,
                app.icon(MapIcon.Symbol.SEARCH, "找用户", PAPER, ACCENT, () -> {
                    Bundle source = app.currentScreen();
                    directory(() -> app.restoreScreen(source));
                }), filters);
        Bundle route = app.remember("plaza", null);
        route.putInt("tab", tab);
        route.putBoolean("visited", visited);
        if (tab == 2) {
            matches(body, visited);
            return;
        }
        List<Entry> entries = social.entries(viewer, null);
        entries.removeIf(entry -> entry.author.id.equals(viewer) || (tab == 0
                ? !"public".equals(entry.note.visibility) : !social.follows(viewer, entry.author.id)));
        noteFeed(body, entries, tab == 0 ? "暂无公开笔记" : "暂无关注动态",
                () -> app.restoreScreen(route), true);
        ScrollView scroll = (ScrollView) body.getParent();
        scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> {
            route.putInt("scrollY", y);
            for (int i = 0; i < body.getChildCount(); i++) {
                View row = body.getChildAt(i);
                if (row.getTag() instanceof String && row.getBottom() > y) {
                    route.putString("anchor", (String) row.getTag());
                    route.putInt("offset", y - row.getTop());
                    return;
                }
            }
        });
    }

    private void directory(Runnable back) {
        directory(back, "");
    }

    private void directory(Runnable back, String query) {
        Bundle parent = app.currentScreen();
        LinearLayout body = app.openPage("找用户", "广场", back, null);
        Bundle state = app.remember("directory", null);
        if ("plaza".equals(parent.getString("kind")) || "friends".equals(parent.getString("kind"))) {
            state.putBundle("parent", parent);
        }
        List<User> users = social.users();
        users.removeIf(user -> user.id.equals(viewer));
        EditText field = app.input("搜索昵称", query, true);
        body.addView(field);
        app.space(body, 10);
        LinearLayout results = app.column();
        body.addView(results);
        Runnable filter = () -> {
            results.removeAllViews();
            state.putString("query", field.getText().toString());
            String keyword = field.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (User user : users) {
                if (user.name.toLowerCase(Locale.ROOT).contains(keyword)) {
                    userCard(results, user, user.bio,
                            () -> profile(user.id, () -> directory(back, field.getText().toString())));
                }
            }
            if (results.getChildCount() == 0) app.emptyState(results, "没有找到该昵称，试试其他关键词");
        };
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { filter.run(); }
        });
        filter.run();
    }

    private void matches(LinearLayout body, boolean visited) {
        body.addView(app.tabs(new String[]{"去过重合度", "想去重合度"}, visited ? 0 : 1,
                target -> plaza(2, target == 0)));
        app.space(body, 10);
        User user = social.user(viewer);
        LinearLayout item = app.card();
        item.addView(app.text("重合度为共同地点数除以双方合计的不同地点数。开启后，只有同样开启匹配的互关好友可看到重合度和共同地点数。",
                13, MUTED, false));
        app.space(item, 6);
        item.addView(app.action(user.matching ? "关闭找搭子" : "开启找搭子",
                user.matching ? PALE : ACCENT, user.matching ? ACCENT : WHITE, () -> {
                    social.updateProfile(viewer, user.name, user.bio, user.avatar, !user.matching);
                    plaza(2, visited);
                }));
        body.addView(item);
        if (!user.matching) return;
        app.space(body, 10);
        if (social.locations(viewer, visited).isEmpty()) {
            app.emptyState(body, visited ? "还没有打卡记录。打卡后，就能看到谁也去过那里。"
                    : "还没有想去的地点。收藏后，就能看到谁也想去。");
            app.space(body, 8);
            body.addView(app.action(visited ? "去地图打卡" : "去地图收藏", ACCENT, WHITE, app::showHome));
            return;
        }
        List<Match> matches = social.matches(viewer, visited);
        if (matches.isEmpty()) {
            app.emptyState(body, visited
                    ? "暂无和你去过相同地点的互关好友"
                    : "暂无和你想去相同地点的互关好友");
        }
        for (Match match : matches) {
            String summary = "重合度 " + match.percent + "% · 共同" + (visited ? "去过 " : "想去 ") + match.shared + " 处";
            userCard(body, match.user, summary, () -> profile(match.user.id, () -> plaza(2, visited)));
        }
    }

    private void userCard(LinearLayout body, User user, String subtitle, Runnable choose) {
        LinearLayout card = app.card();
        LinearLayout row = app.row();
        avatar(row, user, 42);
        app.addGap(row, 10);
        LinearLayout labels = app.column();
        labels.addView(app.text(user.name, 17, INK, true));
        if (!subtitle.isEmpty()) {
            TextView detail = app.text(subtitle, 14, MUTED, false);
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(detail);
        }
        row.addView(labels, app.weighted());
        card.addView(row);
        app.clickableCard(card, choose);
        body.addView(card);
        app.space(body, 8);
    }

    void savedNotes(LinearLayout body, Runnable back) {
        List<Entry> entries = social.entries(viewer, null);
        entries.removeIf(entry -> !social.saved(viewer, entry));
        noteFeed(body, entries, "暂无收藏的可见笔记", back);
    }

    private void noteFeed(LinearLayout body, List<Entry> entries, String emptyMessage, Runnable refresh) {
        noteFeed(body, entries, emptyMessage, refresh, false);
    }

    private void noteFeed(LinearLayout body, List<Entry> entries, String emptyMessage, Runnable refresh,
                          boolean inlineActions) {
        if (entries.isEmpty()) {
            app.emptyState(body, emptyMessage);
            return;
        }
        android.content.res.Configuration config = app.getResources().getConfiguration();
        int columns = config.screenWidthDp >= 360 && config.fontScale <= 1.2f ? 2 : 1;
        for (int i = 0; i < entries.size(); i += columns) {
            LinearLayout line = app.row();
            line.setGravity(Gravity.TOP);
            line.setTag(entries.get(i).note.id);
            line.addView(noteCard(entries.get(i), refresh, inlineActions), app.weighted());
            if (columns == 2) {
                app.addGap(line, 8);
                if (i + 1 < entries.size()) line.addView(noteCard(entries.get(i + 1), refresh, inlineActions), app.weighted());
                else line.addView(new View(app), app.weighted());
            }
            body.addView(line);
            app.space(body, 10);
        }
    }

    private LinearLayout noteCard(Entry entry, Runnable refresh, boolean inlineActions) {
        LinearLayout card = app.card();
        app.pad(card, 9, 9, 9, 4);
        Runnable openNote = () -> noteDetail(entry.author.id, entry.note.id, app.currentScreen());
        app.clickableCard(card, openNote);
        app.addNoteCover(card, entry.note, 132);
        TextView heading = app.text(title(entry), 16, INK, true);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(heading);
        TextView place = app.text(entry.spot.name, 12, ACCENT, false);
        place.setMaxLines(1);
        place.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(place);
        if (viewer.equals(entry.author.id)) {
            card.addView(app.text(Note.LABELS[entry.note.visibilityIndex()], 12, MUTED, false));
        }
        if (!entry.note.body.isEmpty()) {
            app.space(card, 5);
            TextView excerpt = app.text(entry.note.body, 13, MUTED, false);
            excerpt.setMaxLines(3);
            excerpt.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(excerpt);
        }
        if (!entry.note.media.isEmpty()) card.addView(app.text(entry.note.media.size() + " 个附件", 12, MUTED, false));
        LinearLayout author = app.row();
        author.setMinimumHeight(app.dp(48));
        author.setBackground(app.ripple(WHITE, 8));
        author.setContentDescription("打开" + entry.author.name + "的主页");
        author.setFocusable(true);
        author.setOnClickListener(view -> profile(entry.author.id, refresh));
        avatar(author, entry.author, 24);
        app.addGap(author, 5);
        TextView authorName = app.text(entry.author.name, 13, ACCENT, true);
        authorName.setMaxLines(1);
        authorName.setEllipsize(TextUtils.TruncateAt.END);
        author.addView(authorName, app.weighted());
        card.addView(author);
        app.divider(card);
        LinearLayout actions = app.row();
        noteActions(actions, entry, inlineActions ? null : refresh);
        card.addView(actions);
        return card;
    }

    private void noteActions(LinearLayout actions, Entry entry, Runnable refreshPage) {
        actions.removeAllViews();
        // Profiles and saved notes also need to refresh their counters or membership.
        Runnable refresh = refreshPage != null ? refreshPage : () -> noteActions(actions, entry, null);
        boolean liked = social.liked(viewer, entry);
        int likes = social.likes(entry);
        actions.addView(app.toggleIcon(MapIcon.Symbol.HEART, (liked ? "取消赞" : "点赞") + "，" + likes + " 个赞",
                liked, () -> { social.like(viewer, entry); refresh.run(); }));
        TextView count = app.text(String.valueOf(likes), 13, MUTED, false);
        count.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        actions.addView(count, app.weighted());
        actions.addView(app.favoriteButton(social.saved(viewer, entry),
                () -> { social.bookmark(viewer, entry); refresh.run(); }), app.dp(48), app.dp(48));
    }

    private String title(Entry entry) { return entry.note.title.isEmpty() ? "无标题笔记" : entry.note.title; }

    private void noteDetail(String author, String noteId, Bundle parent) {
        Runnable back = () -> app.restoreScreen(parent);
        Entry entry = social.entry(viewer, author, noteId);
        if (entry == null) { app.toast("这条笔记目前不可查看"); back.run(); return; }
        boolean own = viewer.equals(entry.author.id);
        View edit = own ? app.action("编辑", ACCENT, WHITE, () -> app.editOwnNote(entry, () -> {
            if (social.entry(viewer, viewer, entry.note.id) == null) back.run();
            else noteDetail(author, noteId, parent);
        })) : null;
        LinearLayout body = app.openPage("笔记详情", "返回", back, edit);
        Bundle state = app.remember("note", author);
        state.putString("note", noteId);
        state.putBundle("parent", parent);
        LinearLayout card = app.card();
        card.addView(app.text(title(entry), 24, INK, true));
        card.addView(app.text(entry.author.name + (own ? " · " + Note.LABELS[entry.note.visibilityIndex()] : ""),
                14, MUTED, false));
        card.addView(app.flatAction("在地图上看 · " + entry.spot.name, ACCENT,
                () -> app.viewNoteOnMap(entry.spot)));
        app.space(card, 12);
        if (!entry.note.body.isEmpty()) card.addView(app.text(entry.note.body, 16, INK, false));
        int index = 0;
        for (Attachment attachment : entry.note.media) {
            int number = ++index;
            Bitmap bitmap = attachment.video ? null : app.thumbnail(attachment);
            View media;
            if (bitmap != null) {
                ImageView photo = new ImageView(app);
                photo.setAdjustViewBounds(true);
                photo.setMaxHeight(app.dp(300));
                photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                photo.setImageBitmap(bitmap);
                photo.setContentDescription("照片 " + number);
                media = photo;
            } else {
                TextView label = app.text((attachment.video ? "视频 " : "照片 ") + number, 15, ACCENT, true);
                app.pad(label, 12, 13, 12, 13);
                media = label;
            }
            app.clickableCard(media, () -> {
                if (social.entry(viewer, entry.author.id, entry.note.id) != null) app.previewMedia(attachment);
                else { app.toast("这条笔记目前不可查看"); back.run(); }
            });
            card.addView(media, -1, -2);
            app.space(card, 5);
        }
        body.addView(card);
    }

    void inbox() {
        LinearLayout body = app.openPage("消息", "地图", app::showHome, null);
        app.remember("inbox", null);
        List<User> peers = social.users();
        peers.removeIf(user -> !social.friends(viewer, user.id) && social.latest(viewer, user.id) == 0);
        peers.sort(Comparator.comparingLong((User user) -> social.latest(viewer, user.id)).reversed());
        if (peers.isEmpty()) {
            app.emptyState(body, "暂无消息");
            return;
        }
        LinearLayout conversations = app.card();
        app.pad(conversations, 0, 0, 0, 0);
        conversations.setClipToOutline(true);
        for (int i = 0; i < peers.size(); i++) {
            if (i > 0) app.divider(conversations);
            conversations.addView(conversation(peers.get(i)));
        }
        body.addView(conversations);
    }

    private LinearLayout conversation(User peer) {
        List<Message> messages = social.messages(viewer, peer.id);
        Message latest = messages.isEmpty() ? null : messages.get(messages.size() - 1);
        boolean unread = social.unread(viewer, peer.id);
        LinearLayout item = app.row();
        app.pad(item, 13, 12, 13, 12);
        item.setBackground(app.ripple(unread ? PALE : WHITE, 0));
        item.setOnClickListener(view -> chat(peer.id, this::inbox));
        item.setFocusable(true);
        avatar(item, peer, 44);
        app.addGap(item, 10);

        LinearLayout labels = app.column();
        LinearLayout header = app.row();
        TextView name = app.text(peer.name, 16, INK, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name, app.weighted());
        if (latest != null) {
            app.addGap(header, 6);
            int flags = DateUtils.isToday(latest.time) ? DateUtils.FORMAT_SHOW_TIME
                    : DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH;
            TextView time = app.text(DateUtils.formatDateTime(app, latest.time, flags), 11, MUTED, false);
            time.setContentDescription(app.formatTime(latest.time));
            header.addView(time);
        }
        labels.addView(header);
        LinearLayout preview = app.row();
        TextView summary = app.text(latest == null ? "" : latest.body, 13, MUTED, unread);
        summary.setMaxLines(1);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        preview.addView(summary, app.weighted());
        if (unread) {
            app.addGap(preview, 8);
            View dot = new View(app);
            dot.setBackground(app.shape(ACCENT, 4, 0));
            dot.setContentDescription("未读消息");
            preview.addView(dot, app.dp(8), app.dp(8));
        }
        if (latest != null) labels.addView(preview);
        item.addView(labels, app.weighted());
        return item;
    }

    private void chat(String peer, Runnable back) {
        chat(peer, back, app.currentScreen(), "");
    }

    private void chat(String peer, Runnable back, Bundle parent, String draft) {
        social.markRead(viewer, peer);
        LinearLayout body = app.openPage(social.user(peer).name, "返回", back, null);
        Bundle state = app.remember("chat", peer);
        state.putBundle("parent", parent);
        List<Message> messages = social.messages(viewer, peer);
        for (Message message : messages) {
            boolean own = message.sender.equals(viewer);
            LinearLayout bubble = app.column();
            bubble.setBackground(app.shape(own ? PALE : WHITE, 15, BORDER));
            app.pad(bubble, 11, 7, 11, 7);
            TextView content = app.text(message.body, 16, INK, false);
            content.setTextIsSelectable(true);
            bubble.addView(content);
            bubble.addView(app.text(app.formatTime(message.time), 11, MUTED, false));
            LinearLayout line = app.row();
            line.setGravity(own ? Gravity.END : Gravity.START);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMargins(own ? app.dp(36) : 0, 0, own ? 0 : app.dp(36), app.dp(9));
            line.addView(bubble, params);
            body.addView(line);
        }
        if (!social.friends(viewer, peer)) {
            app.emptyState(body, "已解除好友关系");
            return;
        }
        LinearLayout composer = app.row();
        composer.setBackgroundColor(WHITE);
        app.pad(composer, 14, 6, 14, 8);
        EditText field = app.input("输入消息", draft, true);
        state.putString("draft", draft);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { state.putString("draft", s.toString()); }
        });
        composer.addView(field, app.weighted());
        app.addGap(composer, 8);
        composer.addView(app.icon(MapIcon.Symbol.SEND, "发送", PALE, ACCENT, () -> {
            String message = field.getText().toString().trim();
            if (message.isEmpty()) { field.setError("请输入消息"); return; }
            if (message.length() > 1000) { field.setError("消息最多 1000 个字符"); return; }
            social.send(viewer, peer, message);
            chat(peer, back, parent, "");
        }));
        ScrollView scroll = (ScrollView) body.getParent();
        LinearLayout screen = (LinearLayout) scroll.getParent();
        app.divider(screen);
        screen.addView(composer);
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

}
