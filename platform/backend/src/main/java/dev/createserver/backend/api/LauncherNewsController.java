package dev.createserver.backend.api;

import dev.createserver.backend.broadcast.LauncherNews;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/launcher/news")
public class LauncherNewsController {
   private final LauncherNews news;

   public LauncherNewsController(LauncherNews news) {
      this.news = news;
   }

   @GetMapping
   public List<LauncherNews.Item> list(@RequestParam(defaultValue = "false") boolean markdown) {
      return this.news.list(markdown);
   }
}
