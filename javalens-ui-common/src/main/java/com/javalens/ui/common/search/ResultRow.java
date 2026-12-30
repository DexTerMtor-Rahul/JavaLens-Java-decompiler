package com.javalens.ui.common.search;

/** One row of the results: a group, something found, or a row about the results themselves. */
public sealed interface ResultRow permits ResultGroup, Found, Overview.Section, Overview.Action {
}
