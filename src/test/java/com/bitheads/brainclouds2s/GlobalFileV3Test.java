package com.bitheads.brainclouds2s;

//----------------------------------------------------
// brainCloud client source code
// Copyright 2026 bitHeads, inc.
//----------------------------------------------------

import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

import org.json.JSONObject;
import org.junit.AfterClass;
import org.junit.Test;
import org.junit.runner.Description;
import org.junit.runner.OrderWith;
import org.junit.runner.manipulation.Ordering;

/**
 * Integration tests for BrainCloudS2SGlobalFileV3.
 *
 * Tests run in SEQUENCE order (create folder → upload → query → mutate → cleanup).
 *
 * Shared state (treeId, fileId, fileVersion) is held in static fields because
 * JUnit creates a new class instance per test method while @Before/@After re-auth
 * each time.
 */
@OrderWith(GlobalFileV3Test.InSequence.class)
public class GlobalFileV3Test extends TestFixtureBase {

    static final List<String> SEQUENCE = Arrays.asList(
        "getGlobalFileList",
        "lookupFolder",
        "createFolder",
        "uploadGlobalFile",
        "getFileInfo",
        "getFileInfoSimple",
        "checkFilenameExists",
        "checkFullpathFilenameExists",
        "getGlobalCDNUrl",
        "copyGlobalFile",
        "moveGlobalFile",
        "renameFolder",
        "deleteGlobalFiles",
        "deleteFolder");

    public static class InSequence implements Ordering.Factory {
        @Override
        public Ordering create(Ordering.Context context) {
            return new Ordering() {
                @Override
                protected List<Description> orderItems(Collection<Description> descriptions) {
                    List<Description> ordered = new ArrayList<>(descriptions);
                    ordered.sort((a, b) -> rank(a) - rank(b));
                    return ordered;
                }
            };
        }

        private static int rank(Description d) {
            int i = d.getMethodName() == null ? -1 : SEQUENCE.indexOf(d.getMethodName());
            return i < 0 ? Integer.MAX_VALUE : i;
        }
    }

    // Static so they survive JUnit's per-test class instantiation
    private static String gfv3FolderTreeId = "";
    private static String gfv3FileId = "";
    private static int gfv3FileVersion = 1;
    // Unique per run so parallel runs on the same app don't collide.
    private static final String FOLDER = "ut_" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private static final String RENAMED = FOLDER + "_renamed";

    // -----------------------------------------------------------------------
    // Test 01 (parity: dotnet #8): SysGetGlobalFileList
    // -----------------------------------------------------------------------
    @Test
    public void getGlobalFileList() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysGetGlobalFileList("", true, tr);
        assertSuccess("SysGetGlobalFileList", tr.getResult(_s2sClient));

        // The tests below work inside s2s_test_folder; create it if this app doesn't have it yet.
        TestResult lookup = new TestResult();
        _s2sClient.getGlobalFileV3().sysLookupFolder("s2s_test_folder", lookup);
        JSONObject found = lookup.getResult(_s2sClient);
        if (found == null || found.optInt("status") != 200) {
            TestResult create = new TestResult();
            _s2sClient.getGlobalFileV3().sysCreateFolder("", -1, "s2s_test_folder",
                    "S2S integration test root", false, create);
            create.getResult(_s2sClient);
        }
    }

    // -----------------------------------------------------------------------
    // Test 02 (parity: dotnet #9): SysLookupFolder
    // -----------------------------------------------------------------------
    @Test
    public void lookupFolder() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysLookupFolder("s2s_test_folder", tr);
        assertSuccess("SysLookupFolder", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 03 (parity: dotnet #10): SysCreateFolder — captures treeId
    // -----------------------------------------------------------------------
    @Test
    public void createFolder() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysCreateFolder(
                "s2s_test_folder", -1, FOLDER,
                "S2S integration test folder", false, tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertSuccess("SysCreateFolder", result);
        try {
            gfv3FolderTreeId = result.getJSONObject("data").getString("createdTreeId");
        } catch (Exception e) {
            fail("SysCreateFolder did not return createdTreeId: " +
                    (result != null ? result.toString() : "null"));
        }
    }

    // -----------------------------------------------------------------------
    // Test 04 (parity: dotnet #11): UploadGlobalFile — captures fileId / version
    // -----------------------------------------------------------------------
    @Test
    public void uploadGlobalFile() {
        byte[] fileData = "Hello from brainCloud S2S Java file upload test!".getBytes();
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().uploadGlobalFile(
                gfv3FolderTreeId, "s2s_test_file.txt", true, fileData, tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertSuccess("UploadGlobalFile", result);
        try {
            JSONObject fd = result.getJSONObject("data")
                                  .getJSONObject("fileDetails")
                                  .getJSONObject("fileDetails");
            gfv3FileId = fd.getString("fileId");
            gfv3FileVersion = fd.getInt("version");
        } catch (Exception e) {
            fail("UploadGlobalFile did not return fileId/version: " +
                    (result != null ? result.toString() : "null"));
        }
    }

    // -----------------------------------------------------------------------
    // Test 05 (parity: dotnet #12): SysGetFileInfo
    // -----------------------------------------------------------------------
    @Test
    public void getFileInfo() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysGetFileInfo(gfv3FileId, tr);
        assertSuccess("SysGetFileInfo", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 06 (parity: dotnet #13): SysGetFileInfoSimple
    // -----------------------------------------------------------------------
    @Test
    public void getFileInfoSimple() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysGetFileInfoSimple(
                "s2s_test_folder/" + FOLDER, "s2s_test_file.txt", tr);
        assertSuccess("SysGetFileInfoSimple", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 07 (parity: dotnet #14): SysCheckFilenameExists
    // -----------------------------------------------------------------------
    @Test
    public void checkFilenameExists() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysCheckFilenameExists(
                "s2s_test_folder/" + FOLDER, "s2s_test_file.txt", tr);
        assertSuccess("SysCheckFilenameExists", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 08 (parity: dotnet #15): SysCheckFullpathFilenameExists
    // -----------------------------------------------------------------------
    @Test
    public void checkFullpathFilenameExists() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysCheckFullpathFilenameExists(
                "s2s_test_folder/" + FOLDER + "/s2s_test_file.txt", tr);
        assertSuccess("SysCheckFullpathFilenameExists", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 09 (parity: dotnet #16): SysGetGlobalCDNUrl
    // -----------------------------------------------------------------------
    @Test
    public void getGlobalCDNUrl() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysGetGlobalCDNUrl(gfv3FileId, tr);
        assertSuccess("SysGetGlobalCDNUrl", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 10 (parity: dotnet #17): SysCopyGlobalFile
    // -----------------------------------------------------------------------
    @Test
    public void copyGlobalFile() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysCopyGlobalFile(
                gfv3FileId, gfv3FileVersion, gfv3FolderTreeId, -1,
                "s2s_file_copy.txt", true, tr);
        assertSuccess("SysCopyGlobalFile", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 11 (parity: dotnet #18): SysMoveGlobalFile
    // -----------------------------------------------------------------------
    @Test
    public void moveGlobalFile() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysMoveGlobalFile(
                gfv3FileId, gfv3FileVersion, gfv3FolderTreeId, -1,
                "s2s_file_moved.txt", true, tr);
        assertSuccess("SysMoveGlobalFile", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 12 (parity: dotnet #19): SysRenameFolder
    // -----------------------------------------------------------------------
    @Test
    public void renameFolder() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysRenameFolder(
                gfv3FolderTreeId, -1, RENAMED, tr);
        assertSuccess("SysRenameFolder", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 13 (parity: dotnet #20): SysDeleteGlobalFiles — cleanup files
    // -----------------------------------------------------------------------
    @Test
    public void deleteGlobalFiles() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysDeleteGlobalFiles(
                gfv3FolderTreeId, "s2s_test_folder/" + RENAMED, -1, true, tr);
        assertSuccess("SysDeleteGlobalFiles", tr.getResult(_s2sClient));
    }

    // -----------------------------------------------------------------------
    // Test 14 (parity: dotnet #21): SysDeleteFolder — cleanup folder
    // -----------------------------------------------------------------------
    @Test
    public void deleteFolder() {
        TestResult tr = new TestResult();
        _s2sClient.getGlobalFileV3().sysDeleteFolder(
                gfv3FolderTreeId, "s2s_test_folder/" + RENAMED, -1, true, tr);
        assertSuccess("SysDeleteFolder", tr.getResult(_s2sClient));
    }

    // Not a test: removes this run's folder if a step failed before deleteFolder.
    @AfterClass
    public static void cleanupFolder() {
        BrainCloudS2S client = newClient(false, null);
        TestResult auth = new TestResult();
        client.authenticate(auth);
        auth.getResult(client);
        for (String name : new String[] { FOLDER, RENAMED }) {
            String path = "s2s_test_folder/" + name;
            TestResult lookup = new TestResult();
            client.getGlobalFileV3().sysLookupFolder(path, lookup);
            JSONObject found = lookup.getResult(client);
            String treeId = found != null && found.optInt("status") == 200 && found.optJSONObject("data") != null
                    ? found.getJSONObject("data").optString("treeId", "") : "";
            if (treeId.isEmpty()) continue;
            TestResult del = new TestResult();
            client.getGlobalFileV3().sysDeleteFolder(treeId, path, -1, true, del);
            del.getResult(client);
        }
        client.disconnect();
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------
    private void assertSuccess(String testName, JSONObject result) {
        if (result == null || result.getInt("status") != 200) {
            fail(testName + " failed: " + (result != null ? result.toString() : "null"));
        }
    }
}
