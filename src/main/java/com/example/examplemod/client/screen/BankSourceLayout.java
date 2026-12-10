package com.example.examplemod.client.screen;

/** One primary account plus up to eight personal accounts, in page coordinates. */
record BankSourceLayout(int pageHeight, int personalCount) {
    SocialHubLayout.Rect panel() {
        int height = 72 + 29 * (personalCount + 1);
        return new SocialHubLayout.Rect(60, (pageHeight - height) / 2, CommunityV2Layout.WIDTH - 120, height);
    }

    SocialHubLayout.Rect option(int index) {
        var box = panel();
        return new SocialHubLayout.Rect(box.x()+12, box.y()+31+29*index, box.width()-24, 25);
    }

    SocialHubLayout.Rect cancel() {
        var box = panel();
        return new SocialHubLayout.Rect(box.x()+12, box.bottom()-34, box.width()-24, 24);
    }
}
