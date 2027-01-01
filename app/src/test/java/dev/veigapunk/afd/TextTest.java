package dev.veigapunk.afd;

import static org.junit.Assert.*;

import org.junit.Test;

public class TextTest {
    @Test public void links() {
        assertEquals("https://x.com/a/status/1?s=20", Links.find("https://x.com/a/status/1?s=20"));
        assertEquals("https://vm.tiktok.com/Z/", Links.find("Look: \"cat\" https://vm.tiktok.com/Z/."));
        assertEquals("https://b.example/2", Links.find("see https://a.example/1\nhttps://b.example/2"));
        assertEquals("https://e.example/a_(b)", Links.find("(https://e.example/a_(b))"));
        assertEquals("https://x.com/a/status/1", Links.find(" x.com/a/status/1 "));
        assertNull(Links.find("no link here"));
        assertNull(Links.find("file:///data/data/secret"));
        assertNull(Links.find(null));
    }

    @Test public void progress() {
        Progress p = Progress.parse("@p\t5000000\t20000000\tNA\t6\tavc1");
        assertEquals(25, p.percent());
        assertEquals("5.0 MB of 20 MB · 0:06 left", p.detail());
        p = Progress.parse("@p\t500\tNA\t1000.0\tNA\tnone");
        assertEquals(50, p.percent());
        assertEquals("Audio: 1 kB of 1 kB", p.detail());
        assertEquals(-1, Progress.parse("@p\t500\tNA\tNA\tNA\tNA").percent());
        assertEquals("1:02:03", Progress.time(3723));
    }

    @Test public void problems() {
        assertEquals("There is no video in this post.", Problem.of("ERROR: [twitter] 1: No video could be found in this tweet").text());
        assertFalse(Problem.of("ERROR: [x] 1: This video is DRM protected").updateMayHelp());
        assertEquals("No connection. Check the internet and try again.",
                Problem.of("WARNING: x\nERROR: [generic] Unable to download webpage: [Errno 7] No address associated with hostname (caused by ...)").text());
        assertEquals("Something new broke", Problem.of("ERROR: [vimeo] 12: Something new broke; please report this issue on https://github.com/").text());
        assertTrue(Problem.of("").updateMayHelp());
    }
}
