package dev.createserver.backend.publication;

import dev.createserver.backend.account.AccountFailure;
import java.net.URI;
import java.util.Set;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.BulletList;
import org.commonmark.node.Code;
import org.commonmark.node.Document;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.OrderedList;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.Parser;

public final class PublicationMarkdown {
   private static final Parser PARSER = Parser.builder().build();

   private PublicationMarkdown() {
   }

   public static String format(String value, String fallback) {
      String format = value == null ? fallback : value;
      if (!Set.of("PLAIN", "MARKDOWN").contains(format)) {
         throw new AccountFailure(400, "INVALID_CONTENT_FORMAT");
      } else {
         return format;
      }
   }

   public static PublicationMarkdown.Rendered body(String source) {
      return render(PARSER.parse(source), 0, 0);
   }

   public static PublicationMarkdown.Rendered message(String title, String source) {
      PublicationMarkdown.Rendered body = body(source);
      return new PublicationMarkdown.Rendered(
         "<b>" + escape(title) + "</b>" + (body.html().isBlank() ? "" : "\n\n" + body.html()), title + (body.plain().isBlank() ? "" : "\n\n" + body.plain())
      );
   }

   public static PublicationMarkdown.Rendered validate(String title, String source, boolean photo) {
      PublicationMarkdown.Rendered result = message(title, source);
      if (visibleLength(result.html()) <= (photo ? 1024 : 4096) && body(source).plain().length() <= 4000) {
         return result;
      } else {
         throw new AccountFailure(400, "MARKDOWN_TOO_LONG");
      }
   }

   public static int visibleLength(String html) {
      return html.replaceAll("</?[^>]+>", "").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&").length();
   }

   private static PublicationMarkdown.Rendered render(Node node, int depth, int quotes) {
      if (depth > 64) {
         throw new AccountFailure(400, "MARKDOWN_TOO_DEEP");
      } else if (node instanceof Text text) {
         return literal(text.getLiteral());
      } else if (node instanceof Code code) {
         return new PublicationMarkdown.Rendered("<code>" + escape(code.getLiteral()) + "</code>", code.getLiteral());
      } else if (node instanceof FencedCodeBlock code) {
         return code(code.getLiteral());
      } else if (node instanceof IndentedCodeBlock code) {
         return code(code.getLiteral());
      } else if (node instanceof HtmlInline html) {
         return literal(html.getLiteral());
      } else if (node instanceof HtmlBlock html) {
         return block(literal(html.getLiteral()));
      } else if (!(node instanceof SoftLineBreak) && !(node instanceof HardLineBreak)) {
         if (node instanceof ThematicBreak) {
            return new PublicationMarkdown.Rendered("────────\n\n", "────────\n\n");
         } else if (!(node instanceof BulletList) && !(node instanceof OrderedList)) {
            PublicationMarkdown.Rendered children = children(node, depth + 1, node instanceof BlockQuote ? quotes + 1 : quotes);
            if (node instanceof Emphasis) {
               return wrap("i", children);
            } else if (node instanceof StrongEmphasis) {
               return wrap("b", children);
            } else if (node instanceof Heading) {
               return block(wrap("b", trim(children)));
            } else if (node instanceof Paragraph) {
               return block(trim(children));
            } else if (node instanceof BlockQuote) {
               return block(quotes == 0 ? wrap("blockquote", trim(children)) : trim(children));
            } else if (node instanceof Link link) {
               String url = safeUrl(link.getDestination());
               if (url == null) {
                  return children;
               } else {
                  String plain = children.plain().equals(url) ? url : children.plain() + " (" + url + ")";
                  return new PublicationMarkdown.Rendered(
                     protectedCode(children.html())
                        ? children.html() + " (" + escape(url) + ")"
                        : "<a href=\"" + escape(url) + "\">" + children.html() + "</a>",
                     plain
                  );
               }
            } else if (node instanceof Image) {
               return children;
            } else {
               return node instanceof Document ? trim(children) : children;
            }
         } else {
            StringBuilder html = new StringBuilder();
            StringBuilder plain = new StringBuilder();
            int number = node instanceof OrderedList list ? list.getStartNumber() : 1;

            for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
               PublicationMarkdown.Rendered item = trim(render(child, depth + 1, quotes));
               String prefix = node instanceof OrderedList ? number++ + ". " : "• ";
               html.append(prefix).append(item.html()).append('\n');
               plain.append(prefix).append(item.plain()).append('\n');
            }

            return block(trim(new PublicationMarkdown.Rendered(html.toString(), plain.toString())));
         }
      } else {
         return new PublicationMarkdown.Rendered("\n", "\n");
      }
   }

   private static PublicationMarkdown.Rendered children(Node parent, int depth, int quotes) {
      StringBuilder html = new StringBuilder();
      StringBuilder plain = new StringBuilder();

      for (Node n = parent.getFirstChild(); n != null; n = n.getNext()) {
         PublicationMarkdown.Rendered r = render(n, depth, quotes);
         html.append(r.html());
         plain.append(r.plain());
      }

      return new PublicationMarkdown.Rendered(html.toString(), plain.toString());
   }

   private static PublicationMarkdown.Rendered literal(String value) {
      return new PublicationMarkdown.Rendered(escape(value), value);
   }

   private static boolean protectedCode(String html) {
      return html.contains("<code>") || html.contains("<pre>");
   }

   private static PublicationMarkdown.Rendered wrap(String tag, PublicationMarkdown.Rendered value) {
      return protectedCode(value.html()) ? value : new PublicationMarkdown.Rendered("<" + tag + ">" + value.html() + "</" + tag + ">", value.plain());
   }

   private static PublicationMarkdown.Rendered trim(PublicationMarkdown.Rendered value) {
      return new PublicationMarkdown.Rendered(value.html().replaceFirst("[\\r\\n]+$", ""), value.plain().replaceFirst("[\\r\\n]+$", ""));
   }

   private static PublicationMarkdown.Rendered block(PublicationMarkdown.Rendered value) {
      return new PublicationMarkdown.Rendered(value.html() + "\n\n", value.plain() + "\n\n");
   }

   private static PublicationMarkdown.Rendered code(String value) {
      String text = value.endsWith("\n") ? value.substring(0, value.length() - 1) : value;
      return block(new PublicationMarkdown.Rendered("<pre><code>" + escape(text) + "</code></pre>", text));
   }

   public static String escape(String value) {
      return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
   }

   private static String safeUrl(String value) {
      try {
         URI uri = URI.create(value);
         if (value.codePoints().anyMatch(Character::isISOControl)) {
            return null;
         }

         String scheme = uri.getScheme();
         if (scheme != null && (scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) {
            return uri.getHost() != null && uri.getRawUserInfo() == null ? value : null;
         }

         if (scheme != null && scheme.equalsIgnoreCase("mailto") && uri.getSchemeSpecificPart().matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+")) {
            return value;
         }
      } catch (IllegalArgumentException var3) {
      }

      return null;
   }

   public record Rendered(String html, String plain) {
   }
}
