package com.guacrs.aihub.provider.js

import com.guacrs.aihub.provider.SiteSpec

/**
 * Shared scripts. Each provider file only supplies URLs and selector lists.
 * Scripts search open shadow roots, because Gemini's composer lives in one.
 */
object ConnectorScripts {
    private val helpers = """
        function visible(el) {
          if (!el) return false;
          try {
            var style = window.getComputedStyle(el);
            if (!style || style.display === "none" || style.visibility === "hidden") return false;
          } catch (e) { return false; }
          var rect = el.getBoundingClientRect();
          return rect.width > 1 && rect.height > 1;
        }
        function queryDeepAll(selector) {
          var out = [];
          var queue = [document];
          var seen = [];
          while (queue.length) {
            var root = queue.shift();
            if (!root || seen.indexOf(root) !== -1) continue;
            seen.push(root);
            var found = [];
            try { found = root.querySelectorAll(selector); } catch (e) { found = []; }
            for (var i = 0; i < found.length; i++) out.push(found[i]);
            var all = [];
            try { all = root.querySelectorAll("*"); } catch (e2) { all = []; }
            for (var j = 0; j < all.length; j++) {
              if (all[j].shadowRoot) queue.push(all[j].shadowRoot);
            }
          }
          return out;
        }
        function queryDeep(selector) {
          var all = queryDeepAll(selector);
          for (var i = 0; i < all.length; i++) if (visible(all[i])) return all[i];
          return all.length ? all[0] : null;
        }
    """.trimIndent()

    fun probe(spec: SiteSpec): String = script(
        "probe",
        """
        var bodyText = ((document.body && document.body.innerText) || "").slice(0, 6000).toLowerCase();
        var blocked = ["may not be secure", "couldn't sign you in", "couldn\u2019t sign you in", "browser or app may not be secure"];
        for (var b = 0; b < blocked.length; b++) {
          if (bodyText.indexOf(blocked[b]) !== -1) return {state:"blocked", hasInput:false, detail:blocked[b]};
        }
        var inputSelectors = ${jsStringArray(spec.inputSelectors)};
        var hasInput = false;
        var via = "";
        for (var i = 0; i < inputSelectors.length; i++) {
          if (visible(queryDeep(inputSelectors[i]))) { hasInput = true; via = inputSelectors[i]; break; }
        }
        var href = String(location.href || "");
        var hints = ${jsStringArray(spec.loginUrlHints)};
        var loginUrl = false;
        var lower = href.toLowerCase();
        for (var h = 0; h < hints.length; h++) {
          if (lower.indexOf(hints[h].toLowerCase()) !== -1) loginUrl = true;
        }
        if (hasInput && !loginUrl) return {state:"in", hasInput:true, detail:via};
        if (loginUrl) return {state:"out", hasInput:false, detail:href};
        if (hasInput) return {state:"in", hasInput:true, detail:via};
        return {state:"unknown", hasInput:false, detail:href};
        """,
    )

    fun clickNewChat(spec: SiteSpec): String = script(
        "newchat",
        """
        var selectors = ${jsStringArray(spec.newChatSelectors)};
        for (var i = 0; i < selectors.length; i++) {
          var el = queryDeep(selectors[i]);
          if (visible(el)) { el.click(); return {ok:true, via:selectors[i]}; }
        }
        return {ok:false, error:"new_chat_not_found"};
        """,
    )

    fun fill(spec: SiteSpec, prompt: String): String = script(
        "fill",
        """
        var selectors = ${jsStringArray(spec.inputSelectors)};
        var el = null;
        var via = "";
        for (var i = 0; i < selectors.length; i++) {
          var found = queryDeep(selectors[i]);
          if (visible(found)) { el = found; via = selectors[i]; break; }
        }
        if (!el) return {ok:false, error:"input_not_found"};
        var text = ${jsString(prompt)};
        el.focus();
        var tag = (el.tagName || "").toUpperCase();
        if (tag === "TEXTAREA" || tag === "INPUT") {
          var proto = tag === "TEXTAREA" ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
          var desc = Object.getOwnPropertyDescriptor(proto, "value");
          if (desc && desc.set) desc.set.call(el, text); else el.value = text;
          el.dispatchEvent(new Event("input", {bubbles:true}));
          el.dispatchEvent(new Event("change", {bubbles:true}));
        } else {
          var sel = window.getSelection();
          var range = document.createRange();
          range.selectNodeContents(el);
          sel.removeAllRanges();
          sel.addRange(range);
          var inserted = false;
          try { inserted = document.execCommand("insertText", false, text); } catch (e) { inserted = false; }
          if (!inserted) {
            el.textContent = text;
            el.dispatchEvent(new InputEvent("input", {bubbles:true, data:text, inputType:"insertText"}));
          }
        }
        return {ok:true, via:via};
        """,
    )

    fun send(spec: SiteSpec): String = script(
        "send",
        """
        var selectors = ${jsStringArray(spec.sendSelectors)};
        for (var i = 0; i < selectors.length; i++) {
          var button = queryDeep(selectors[i]);
          if (visible(button) && !button.disabled && button.getAttribute("aria-disabled") !== "true") {
            button.click();
            return {ok:true, via:selectors[i]};
          }
        }
        var inputs = ${jsStringArray(spec.inputSelectors)};
        var el = null;
        for (var j = 0; j < inputs.length; j++) {
          var found = queryDeep(inputs[j]);
          if (visible(found)) { el = found; break; }
        }
        if (!el) return {ok:false, error:"send_not_found"};
        var eventInit = {key:"Enter", code:"Enter", keyCode:13, which:13, bubbles:true, cancelable:true};
        el.dispatchEvent(new KeyboardEvent("keydown", eventInit));
        el.dispatchEvent(new KeyboardEvent("keyup", eventInit));
        return {ok:true, via:"enter"};
        """,
    )

    fun read(spec: SiteSpec): String = script(
        "read",
        """
        var answerSelectors = ${jsStringArray(spec.answerSelectors)};
        var html = "";
        for (var i = 0; i < answerSelectors.length; i++) {
          var nodes = queryDeepAll(answerSelectors[i]);
          var visibleNodes = [];
          for (var n = 0; n < nodes.length; n++) if (visible(nodes[n])) visibleNodes.push(nodes[n]);
          var pool = visibleNodes.length ? visibleNodes : nodes;
          if (pool.length) {
            var last = pool[pool.length - 1];
            html = last.innerHTML || last.innerText || "";
            if (html && html.trim()) break;
          }
        }
        var stopSelectors = ${jsStringArray(spec.stopSelectors)};
        var generating = false;
        for (var s = 0; s < stopSelectors.length; s++) {
          if (visible(queryDeep(stopSelectors[s]))) { generating = true; break; }
        }
        return {html:html, generating:generating};
        """,
    )

    private fun script(tag: String, body: String): String = """
        (function() {
          /* aihub:$tag */
          try {
            $helpers
            $body
          } catch (e) {
            return {ok:false, state:"unknown", hasInput:false, error:String(e && e.message || e), detail:String(e && e.message || e), html:"", generating:false};
          }
        })()
    """.trimIndent()
}
