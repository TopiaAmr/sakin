package app.sakin.launcher.settings

/** The pages of the pager, left to right when all are on. */
enum class Page { EXPENSES, INBOX, HOME, FEED }

object Pages {
    /** The pager's pages in order: Expenses and AI Today can be switched off; Inbox and Home are always there. */
    fun visible(expenses: Boolean, aiToday: Boolean): List<Page> = buildList {
        if (expenses) add(Page.EXPENSES)
        add(Page.INBOX)
        add(Page.HOME)
        if (aiToday) add(Page.FEED)
    }
}
