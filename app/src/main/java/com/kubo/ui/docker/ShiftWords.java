package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Draft;
import com.kubo.docker.EngineFile;
import com.kubo.docker.Known;
import com.kubo.docker.Shift;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile.Service;

/**
 * A change of a stack's files as it is told.
 *
 * @param about  what it is about
 * @param before empty when there was nothing
 * @param after  empty when there is nothing any more
 */
record ShiftWords(String about, String before, String after) {

    static ShiftWords of(Shift its, Draft draft) {
        Service was = draft.then().service(its.service());
        Service now = draft.file().service(its.service());
        boolean fresh = its.before().isEmpty();
        boolean gone = its.after().isEmpty();
        String what = its.what();
        return switch (its.kind()) {
            case ADDED -> new ShiftWords(t("image"), "", image(its.after()));
            case DROPPED -> new ShiftWords(t("image"), image(its.before()), "");
            case IMAGE -> Box.program(its.before()).equals(Box.program(its.after())) && its.before().contains(":") && its.after().contains(":")
                    ? new ShiftWords(t("image"), Box.tag(its.before()), Box.tag(its.after()))
                    : new ShiftWords(t("image"), image(its.before()), image(its.after()));
            case PORT -> new ShiftWords(t("port"), door(its.before()), door(its.after()));
            case GIVE -> new ShiftWords(what, given(its.before()), given(its.after()));
            case VARIABLE, ENV -> new ShiftWords(what, value(what, its.before(), fresh && !gone), value(what, its.after(), gone && !fresh));
            case NETWORK -> new ShiftWords(t("network"), fresh ? "" : BenchWords.net(what), gone ? "" : BenchWords.net(what));
            case NEED -> new ShiftWords(t("waits for"), needed(what, its.before()), needed(what, its.after()));
            case MEMORY -> new ShiftWords(t("memory"), memory(its.before()), memory(its.after()));
            case CORES -> new ShiftWords(t("cores"), fresh ? t("no limit") : its.before(), gone ? t("no limit") : its.after());
            case COMES -> comes(its.before(), its.after());
            case LOG -> new ShiftWords(Words.context("container", "log"), BenchTold.log(EngineFile.given(was.log(), draft.usual())),
                    BenchTold.log(EngineFile.given(now.log(), draft.usual())));
            case CHECK -> new ShiftWords(Words.context("container", "health"),
                    was.check() == null || was.check().off() ? t("nobody checks it") : was.check().test(),
                    now.check() == null || now.check().off() ? t("nobody checks it") : now.check().test());
            case COMMAND -> new ShiftWords(Words.context("compose", "runs"), fresh ? t("what its image runs") : its.before(),
                    gone ? t("what its image runs") : its.after());
            case USER -> new ShiftWords(t("account"), fresh ? t("the one of its image") : its.before(),
                    gone ? t("the one of its image") : its.after());
            case OTHER -> new ShiftWords(t("other settings"), "", t("changed"));
            case NET -> new ShiftWords(what, fresh ? "" : net(its.before()), gone ? "" : net(its.after()));
            case STORE -> new ShiftWords(what, gone ? t("stays on the server") : "", fresh ? t("new") : "");
        };
    }

    private static String image(String reference) {
        return reference.isEmpty() ? t("built here") : BoxWords.program(reference) + (Box.tag(reference).isEmpty() ? "" : " " + Box.tag(reference));
    }

    /** "8443:80, this server only" */
    private static String door(String said) {
        String its = said.replaceFirst("^127[0-9.]*:|^\\[::1]:", "");
        return its.equals(said) ? said : its + ", " + t("this server only");
    }

    private static String given(String said) {
        String its = said.replaceFirst(":ro$", "");
        String name = its.equals("-") ? t("no name") : its;
        return its.equals(said) ? name : name + ", " + t("read only");
    }

    private static String value(String name, String value, boolean nothing) {
        return nothing ? "" : value.isEmpty() ? t("empty") : Known.secret(name, value) ? "••••••" : BenchWords.shown(value);
    }

    private static String needed(String service, String how) {
        return switch (how) {
            case "" -> "";
            case "service_healthy" -> service + ", " + t("healthy");
            case "service_completed_successfully" -> service + ", " + t("done");
            default -> service;
        };
    }

    /** Two ways of coming back that read alike are told apart by the word Docker has for each. */
    private static ShiftWords comes(String before, String after) {
        String was = BenchTold.comes(before);
        String now = BenchTold.comes(after);
        return was.equals(now) ? new ShiftWords(t("starts again"), before.isEmpty() ? "no" : before, after.isEmpty() ? "no" : after)
                : new ShiftWords(t("starts again"), was, now);
    }

    private static String memory(String bytes) {
        return bytes.isEmpty() ? t("no limit") : BoxWords.whole(Long.parseLong(bytes));
    }

    private static String net(String said) {
        return said.equals("internal") ? t("closed") : t("sees the internet");
    }
}
