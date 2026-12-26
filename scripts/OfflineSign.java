import com.android.apksig.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
/** Run locally with the owner's PKCS12. The password is read from stdin. */
class OfflineSign {
    public static void main(String[] argv)throws Exception{
        if(argv.length!=3)throw new IllegalArgumentException("keystore unsigned.apk signed.apk");
        Console console=System.console();
        char[] password=console==null ? new BufferedReader(new InputStreamReader(System.in)).readLine().toCharArray() : console.readPassword("PKCS12 password: ");
        KeyStore store=KeyStore.getInstance("PKCS12");
        try(InputStream in=Files.newInputStream(Path.of(argv[0]))){store.load(in,password);}
        PrivateKey key=(PrivateKey)store.getKey("videolingo",password);Arrays.fill(password,' ');
        X509Certificate certificate=(X509Certificate)store.getCertificate("videolingo");
        ApkSigner.SignerConfig conf=new ApkSigner.SignerConfig.Builder("videolingo",key,List.of(certificate)).build();
        File output=new File(argv[2]);
        new ApkSigner.Builder(List.of(conf)).setInputApk(new File(argv[1])).setOutputApk(output).setMinSdkVersion(29).setAlignmentPreserved(true).setLibraryPageAlignmentBytes(16384)
            .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true).setV4SigningEnabled(false).build().sign();
        ApkVerifier.Result v=new ApkVerifier.Builder(output).setMinCheckedPlatformVersion(24).build().verify();
        if(!v.isVerified() || !v.isVerifiedUsingV2Scheme() || !v.isVerifiedUsingV3Scheme() ||
           !v.getSignerCertificates().equals(List.of(certificate)))throw new SecurityException("Signature mismatch "+v.getErrors()+" v2="+v.isVerifiedUsingV2Scheme()+" v3="+v.isVerifiedUsingV3Scheme()+" verified="+v.isVerified()+" cert="+v.getSignerCertificates().equals(List.of(certificate)));
        System.out.println("Verified v2 and v3. Certificate SHA256 "+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded())));
    }
}
