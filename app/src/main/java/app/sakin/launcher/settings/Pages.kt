package app.sakin.launcher.settings

/** The pages of the pager, left to right when all are on. */
enum class Page { EXPENSES, INBOX, HOME, FEED }

object Pages {
    /** Whether [index] of [pages] is Home. Gesture code asks this of the *current* list, never of an index captured earlier. */
    fun isHome(pages: List<Page>, index: Int): Boolean = pages.getOrNull(index) == Page.HOME

    /**
     * Where the pager should be after the list changed from [old] to [new] while it was on [currentIndex] of [old]: the same
     * page if it still exists, else Home.
     */
    fun retarget(old: List<Page>, new: List<Page>, currentIndex: Int): Int =
        new.indexOf(old.getOrNull(currentIndex)).takeIf { it >= 0 } ?: new.indexOf(Page.HOME)

    /** The pager's pages in order: Expenses and AI Today can be switched off; Inbox and Home are always there. */
    fun visible(expenses: Boolean, aiToday: Boolean): List<Page> = buildList {
        if (expenses) add(Page.EXPENSES)
        add(Page.INBOX)
        add(Page.HOME)
        if (aiToday) add(Page.FEED)
    }
}
