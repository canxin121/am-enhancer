package cn.cxits.amenhancer;
final class OutputSetupException extends IllegalStateException {
    final String phase;
    OutputSetupException(String phase,String message,Throwable cause){super(message,cause);this.phase=phase;}
}
