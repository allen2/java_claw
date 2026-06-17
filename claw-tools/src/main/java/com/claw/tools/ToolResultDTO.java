package com.claw.tools;

/**
 * 工具执行结果 DTO
 */
public class ToolResultDTO {

    private boolean success;
    private String output;
    private String error;

    public static ToolResultDTO ok(String output) {
        ToolResultDTO r = new ToolResultDTO();
        r.success = true;
        r.output = output;
        return r;
    }

    public static ToolResultDTO fail(String error) {
        ToolResultDTO r = new ToolResultDTO();
        r.success = false;
        r.error = error;
        return r;
    }

    public boolean isSuccess() { return success; }
    public String getOutput() { return output; }
    public String getError() { return error; }
}
