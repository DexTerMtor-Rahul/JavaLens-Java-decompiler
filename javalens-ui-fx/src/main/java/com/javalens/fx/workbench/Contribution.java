package com.javalens.fx.workbench;

/** The one entry point of a feature: it adds its commands, views, editors and status segments. */
public interface Contribution {
    void contribute(Workbench w);
}
