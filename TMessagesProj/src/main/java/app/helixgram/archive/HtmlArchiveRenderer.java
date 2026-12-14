package app.helixgram.archive;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class HtmlArchiveRenderer {

    private static final String[] AVATAR_COLORS = {
            "#E17076", "#FAA774", "#A695E7", "#7BC862",
            "#6EC9CB", "#65AADD", "#EE7AAE", "#F5B851"
    };

    private HtmlArchiveRenderer() {
    }

    public static byte[] render(String chatTitle, long dialogId, List<ArchiveModels.ArchivedMessage> messages) {
        String safeTitle = chatTitle != null && !chatTitle.trim().isEmpty() ? chatTitle.trim() : ("Chat " + dialogId);
        SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
        SimpleDateFormat fullFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

        int totalCount = messages != null ? messages.size() : 0;
        StringBuilder sb = new StringBuilder(Math.max(8192, totalCount * 512));

        sb.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"UTF-8\">\n");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n");
        sb.append("<title>").append(escapeHtml(safeTitle)).append(" — HelixGram Archive</title>\n");
        sb.append("<style>\n");
        sb.append(":root{--bg:#eef2f7;--card:#ffffff;--header:#ffffff;--text:#18222d;--muted:#6c7a89;--border:#dce3ec;--accent:#2b82e3;--reply-bg:#f2f6fb;--deleted-bg:#fde8ea;--deleted-fg:#c92a37;--edited-bg:#fff4dc;--edited-fg:#9a6700;--pill-bg:#eef3f9;--shadow:0 1px 3px rgba(0,0,0,.07)}\n");
        sb.append("html.dark{--bg:#0e1621;--card:#17212b;--header:#17212b;--text:#f5f5f5;--muted:#8b9bb0;--border:#24303f;--accent:#5ca9ff;--reply-bg:#1e2c3a;--deleted-bg:#3b1b22;--deleted-fg:#ff7b86;--edited-bg:#382e18;--edited-fg:#f6c358;--pill-bg:#213040;--shadow:0 1px 4px rgba(0,0,0,.35)}\n");
        sb.append("*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;line-height:1.45}\n");
        sb.append(".topbar{position:sticky;top:0;z-index:20;background:var(--header);border-bottom:1px solid var(--border);padding:12px 16px;box-shadow:var(--shadow)}\n");
        sb.append(".topbar-inner{max-width:880px;margin:0 auto;display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:space-between}\n");
        sb.append(".title-wrap{display:flex;flex-direction:column;min-width:180px}.title{font-size:17px;font-weight:700}.subtitle{font-size:12px;color:var(--muted)}\n");
        sb.append(".controls{display:flex;flex-wrap:wrap;gap:8px;align-items:center;flex:1;justify-content:flex-end}\n");
        sb.append(".search{flex:1;min-width:170px;max-width:280px;padding:7px 11px;border-radius:8px;border:1px solid var(--border);background:var(--bg);color:var(--text);font-size:13px;outline:none}\n");
        sb.append(".search:focus{border-color:var(--accent)}\n");
        sb.append(".btn{padding:7px 11px;border-radius:8px;border:1px solid var(--border);background:var(--pill-bg);color:var(--text);font-size:12px;font-weight:600;cursor:pointer;user-select:none}\n");
        sb.append(".btn.active{background:var(--accent);color:#fff;border-color:var(--accent)}\n");
        sb.append(".container{max-width:880px;margin:0 auto;padding:16px 12px 48px}\n");
        sb.append(".date-divider{text-align:center;margin:18px 0 12px}.date-divider span{display:inline-block;padding:4px 12px;border-radius:999px;background:var(--pill-bg);color:var(--muted);font-size:12px;font-weight:600}\n");
        sb.append(".msg{display:flex;gap:10px;margin-bottom:10px;align-items:flex-start}\n");
        sb.append(".msg.flash .bubble{outline:2px solid var(--accent)}\n");
        sb.append(".avatar{width:36px;height:36px;border-radius:50%;color:#fff;font-weight:700;font-size:13px;display:flex;align-items:center;justify-content:center;flex-shrink:0;margin-top:2px}\n");
        sb.append(".bubble{background:var(--card);border:1px solid var(--border);border-radius:12px;padding:9px 13px;box-shadow:var(--shadow);max-width:100%;min-width:180px;flex:1}\n");
        sb.append(".msg-head{display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin-bottom:4px}\n");
        sb.append(".sender{font-weight:700;font-size:13.5px;color:var(--accent)}\n");
        sb.append(".time{font-size:11.5px;color:var(--muted);margin-left:auto}\n");
        sb.append(".badge{font-size:11px;font-weight:700;padding:1px 7px;border-radius:6px}\n");
        sb.append(".badge-del{background:var(--deleted-bg);color:var(--deleted-fg)}\n");
        sb.append(".badge-edit{background:var(--edited-bg);color:var(--edited-fg)}\n");
        sb.append(".fwd{font-size:12px;color:var(--muted);margin-bottom:5px;font-style:italic}\n");
        sb.append(".reply{display:block;text-decoration:none;color:inherit;background:var(--reply-bg);border-left:3px solid var(--accent);padding:5px 8px;border-radius:6px;margin-bottom:6px;font-size:12.5px}\n");
        sb.append(".reply b{color:var(--accent)}\n");
        sb.append(".text{font-size:14px;word-break:break-word;white-space:normal}\n");
        sb.append(".media{margin-top:7px}\n");
        sb.append(".media img{max-width:100%;max-height:420px;border-radius:8px;display:block}\n");
        sb.append(".media video{max-width:100%;max-height:420px;border-radius:8px;display:block;background:#000}\n");
        sb.append(".media video.round{width:240px;height:240px;border-radius:50%;object-fit:cover}\n");
        sb.append(".media audio{width:100%;max-width:340px}\n");
        sb.append(".file-card{display:inline-flex;align-items:center;gap:8px;padding:8px 12px;border-radius:8px;background:var(--pill-bg);border:1px solid var(--border);color:var(--text);text-decoration:none;font-size:13px;font-weight:600}\n");
        sb.append(".file-card:hover{border-color:var(--accent)}\n");
        sb.append(".media-placeholder{display:inline-block;margin-top:6px;padding:4px 9px;border-radius:6px;background:var(--pill-bg);color:var(--muted);font-size:12px}\n");
        sb.append(".reactions{display:flex;flex-wrap:wrap;gap:6px;margin-top:7px}\n");
        sb.append(".react{font-size:12px;padding:2px 8px;border-radius:999px;background:var(--pill-bg);border:1px solid var(--border)}\n");
        sb.append("details.edits{margin-top:7px;font-size:12.5px;color:var(--muted)}\n");
        sb.append("details.edits summary{cursor:pointer;font-weight:600;color:var(--accent)}\n");
        sb.append(".rev-item{margin-top:5px;padding:5px 8px;border-left:2px solid var(--border);background:var(--bg);border-radius:4px;color:var(--text)}\n");
        sb.append(".rev-date{font-size:11px;color:var(--muted);display:block;margin-bottom:2px}\n");
        sb.append(".hidden{display:none!important}\n");
        sb.append("</style>\n");
        sb.append("<script>(function(){if(window.matchMedia&&window.matchMedia('(prefers-color-scheme: dark)').matches){document.documentElement.classList.add('dark');}})();</script>\n");
        sb.append("</head>\n<body>\n");

        sb.append("<header class=\"topbar\"><div class=\"topbar-inner\">");
        sb.append("<div class=\"title-wrap\"><div class=\"title\">").append(escapeHtml(safeTitle)).append("</div>");
        sb.append("<div class=\"subtitle\" id=\"countLabel\">").append(totalCount).append(" messages</div></div>");
        sb.append("<div class=\"controls\">");
        sb.append("<input class=\"search\" id=\"searchInput\" type=\"search\" placeholder=\"Search messages or senders...\">");
        sb.append("<button class=\"btn\" id=\"filterSpecialBtn\" type=\"button\">Deleted / Edited</button>");
        sb.append("<button class=\"btn\" id=\"themeBtn\" type=\"button\">Theme</button>");
        sb.append("</div></div></header>\n");

        sb.append("<main class=\"container\" id=\"feed\">\n");

        String lastDate = "";
        if (messages != null) {
            for (ArchiveModels.ArchivedMessage msg : messages) {
                if (msg == null) {
                    continue;
                }
                long millis = (long) msg.date * 1000L;
                String dayKey = msg.date > 0 ? dateFmt.format(new Date(millis)) : "Unknown date";
                String timeStr = msg.date > 0 ? timeFmt.format(new Date(millis)) : "--:--";

                if (!dayKey.equals(lastDate)) {
                    lastDate = dayKey;
                    sb.append("<div class=\"date-divider\" data-day=\"").append(escapeHtml(dayKey)).append("\"><span>")
                            .append(escapeHtml(dayKey)).append("</span></div>\n");
                }

                String sender = msg.senderName != null && !msg.senderName.trim().isEmpty()
                        ? msg.senderName.trim()
                        : (msg.senderId != 0 ? "ID " + msg.senderId : "Unknown");
                String initials = computeInitials(sender);
                String avatarColor = AVATAR_COLORS[(int) (Math.abs(msg.senderId != 0 ? msg.senderId : sender.hashCode()) % AVATAR_COLORS.length)];

                boolean hasEdits = msg.editRevisions != null && !msg.editRevisions.isEmpty();
                boolean isSpecial = msg.deletedLocally || hasEdits || msg.editDate > 0;

                sb.append("<article class=\"msg\" id=\"msg-").append(msg.id).append("\" data-day=\"")
                        .append(escapeHtml(dayKey)).append("\" data-special=\"")
                        .append(isSpecial ? "1" : "0").append("\">");

                sb.append("<div class=\"avatar\" style=\"background:").append(avatarColor).append("\">")
                        .append(escapeHtml(initials)).append("</div>");

                sb.append("<div class=\"bubble\">");
                sb.append("<div class=\"msg-head\">");
                sb.append("<span class=\"sender\">").append(escapeHtml(sender)).append("</span>");
                if (msg.deletedLocally) {
                    sb.append("<span class=\"badge badge-del\">[deleted]</span>");
                }
                if (msg.editDate > 0 || hasEdits) {
                    sb.append("<span class=\"badge badge-edit\">edited</span>");
                }
                sb.append("<span class=\"time\" title=\"").append(escapeHtml(msg.date > 0 ? fullFmt.format(new Date(millis)) : ""))
                        .append("\">#").append(msg.id).append(" · ").append(escapeHtml(timeStr)).append("</span>");
                sb.append("</div>");

                if (msg.forwardedFrom != null && !msg.forwardedFrom.isEmpty()) {
                    sb.append("<div class=\"fwd\">Forwarded from ").append(escapeHtml(msg.forwardedFrom)).append("</div>");
                }

                if (msg.replyToMsgId > 0) {
                    String preview = msg.replyPreview != null && !msg.replyPreview.isEmpty()
                            ? msg.replyPreview
                            : ("Message #" + msg.replyToMsgId);
                    sb.append("<a class=\"reply\" href=\"#msg-").append(msg.replyToMsgId).append("\" data-jump=\"msg-")
                            .append(msg.replyToMsgId).append("\"><b>Reply #").append(msg.replyToMsgId).append(":</b> ")
                            .append(escapeHtml(preview)).append("</a>");
                }

                if (msg.text != null && !msg.text.isEmpty()) {
                    sb.append("<div class=\"text\">").append(formatTextHtml(msg.text)).append("</div>");
                }

                renderMediaBlock(sb, msg);

                if (msg.reactions != null && !msg.reactions.isEmpty()) {
                    sb.append("<div class=\"reactions\">");
                    for (String r : msg.reactions) {
                        if (r != null && !r.isEmpty()) {
                            sb.append("<span class=\"react\">").append(escapeHtml(r)).append("</span>");
                        }
                    }
                    sb.append("</div>");
                }

                if (hasEdits) {
                    sb.append("<details class=\"edits\"><summary>Edit history (")
                            .append(msg.editRevisions.size()).append(")</summary>");
                    for (ArchiveModels.EditRevision rev : msg.editRevisions) {
                        if (rev == null) {
                            continue;
                        }
                        String revDate = rev.date > 0 ? fullFmt.format(new Date((long) rev.date * 1000L)) : "";
                        sb.append("<div class=\"rev-item\"><span class=\"rev-date\">")
                                .append(escapeHtml(revDate)).append("</span>")
                                .append(rev.text != null ? formatTextHtml(rev.text) : "<i>(empty)</i>")
                                .append("</div>");
                    }
                    sb.append("</details>");
                }

                sb.append("</div></article>\n");
            }
        }

        sb.append("</main>\n");
        sb.append("<script>\n");
        sb.append("(function(){\n");
        sb.append("  var root=document.documentElement;\n");
        sb.append("  var search=document.getElementById('searchInput');\n");
        sb.append("  var specialBtn=document.getElementById('filterSpecialBtn');\n");
        sb.append("  var themeBtn=document.getElementById('themeBtn');\n");
        sb.append("  var countLabel=document.getElementById('countLabel');\n");
        sb.append("  var msgs=Array.prototype.slice.call(document.querySelectorAll('.msg'));\n");
        sb.append("  var dividers=Array.prototype.slice.call(document.querySelectorAll('.date-divider'));\n");
        sb.append("  var onlySpecial=false;\n");
        sb.append("  function applyFilters(){\n");
        sb.append("    var q=(search.value||'').trim().toLowerCase();\n");
        sb.append("    var visibleDays={};\n");
        sb.append("    var shown=0;\n");
        sb.append("    for(var i=0;i<msgs.length;i++){\n");
        sb.append("      var m=msgs[i];\n");
        sb.append("      var ok=true;\n");
        sb.append("      if(onlySpecial&&m.getAttribute('data-special')!=='1'){ok=false;}\n");
        sb.append("      if(ok&&q){if(m.textContent.toLowerCase().indexOf(q)===-1){ok=false;}}\n");
        sb.append("      if(ok){m.classList.remove('hidden');shown++;visibleDays[m.getAttribute('data-day')]=true;}else{m.classList.add('hidden');}\n");
        sb.append("    }\n");
        sb.append("    for(var j=0;j<dividers.length;j++){\n");
        sb.append("      var d=dividers[j];\n");
        sb.append("      if(visibleDays[d.getAttribute('data-day')]){d.classList.remove('hidden');}else{d.classList.add('hidden');}\n");
        sb.append("    }\n");
        sb.append("    countLabel.textContent=shown+' / '+msgs.length+' messages';\n");
        sb.append("  }\n");
        sb.append("  search.addEventListener('input',applyFilters);\n");
        sb.append("  specialBtn.addEventListener('click',function(){onlySpecial=!onlySpecial;specialBtn.classList.toggle('active',onlySpecial);applyFilters();});\n");
        sb.append("  themeBtn.addEventListener('click',function(){root.classList.toggle('dark');});\n");
        sb.append("  document.addEventListener('click',function(e){\n");
        sb.append("    var a=e.target.closest('a[data-jump]');\n");
        sb.append("    if(!a)return;\n");
        sb.append("    var target=document.getElementById(a.getAttribute('data-jump'));\n");
        sb.append("    if(target){e.preventDefault();target.scrollIntoView({behavior:'smooth',block:'center'});target.classList.add('flash');setTimeout(function(){target.classList.remove('flash');},1500);}\n");
        sb.append("  });\n");
        sb.append("})();\n");
        sb.append("</script>\n</body>\n</html>\n");

        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void renderMediaBlock(StringBuilder sb, ArchiveModels.ArchivedMessage msg) {
        String path = msg.mediaRelativePath;
        String type = msg.mediaType != null ? msg.mediaType : "";
        if (path != null && !path.isEmpty()) {
            String safePath = escapeHtml(path);
            String lower = path.toLowerCase(Locale.US);
            sb.append("<div class=\"media\">");
            if ("photo".equals(type) || ("sticker".equals(type) && (lower.endsWith(".webp") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")))) {
                sb.append("<a href=\"").append(safePath).append("\" target=\"_blank\"><img src=\"").append(safePath).append("\" loading=\"lazy\" alt=\"").append(escapeHtml(type)).append("\"></a>");
            } else if ("round".equals(type)) {
                sb.append("<video class=\"round\" controls preload=\"metadata\" src=\"").append(safePath).append("\"></video>");
            } else if ("video".equals(type) || ("gif".equals(type) && lower.endsWith(".mp4")) || ("sticker".equals(type) && lower.endsWith(".webm"))) {
                sb.append("<video controls preload=\"metadata\" src=\"").append(safePath).append("\"></video>");
            } else if ("voice".equals(type) || "audio".equals(type)) {
                sb.append("<audio controls preload=\"metadata\" src=\"").append(safePath).append("\"></audio>");
            } else {
                String label = extractFileName(path);
                if (msg.fileSize > 0) {
                    label = label + " (" + formatSize(msg.fileSize) + ")";
                }
                sb.append("<a class=\"file-card\" href=\"").append(safePath).append("\" download>").append(escapeHtml(label)).append("</a>");
            }
            sb.append("</div>");
        } else if (!type.isEmpty()) {
            String label = "[" + type + (msg.fileSize > 0 ? ", " + formatSize(msg.fileSize) : "") + "]";
            sb.append("<div class=\"media-placeholder\">").append(escapeHtml(label)).append("</div>");
        }
    }

    private static String extractFileName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 && slash + 1 < path.length() ? path.substring(slash + 1) : path;
    }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String computeInitials(String name) {
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return "?";
        }
        int cp1 = parts[0].codePointAt(0);
        String first = new String(Character.toChars(Character.toUpperCase(cp1)));
        if (parts.length > 1 && !parts[1].isEmpty()) {
            int cp2 = parts[1].codePointAt(0);
            return first + new String(Character.toChars(Character.toUpperCase(cp2)));
        }
        return first;
    }

    private static String formatTextHtml(String raw) {
        return escapeHtml(raw).replace("\r\n", "\n").replace("\n", "<br>");
    }

    private static String escapeHtml(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&#39;");
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        return out.toString();
    }
}
