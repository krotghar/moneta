package app.moneta.app.palette

import app.moneta.app.navigation.TabStacks

/** The root of a section: switches to it and takes off everything above. */
internal fun TabStacks.showRoot(index: Int) {
    if (selected != index) onTabTap(index)
    // A tap on the shown section brings its stack back to the root.
    onTabTap(index)
}
