// Season 3 "germ" clips are 960x1080: the picture on top, a matte of the germs below (tools/germ_matte.py).
// The original Flash clock painted the germs in the clock's colour for the hour; this does the same:
// picture * (1 - matte) + hour colour * matte, blended in (approximately) linear light.
// Compile: fxc /T ps_2_0 /E main /Fo GermEffect.ps GermEffect.fx
sampler2D input : register(s0);
float4 hourColor : register(c0);

float4 main(float2 uv : TEXCOORD) : COLOR
{
    float3 pic = tex2D(input, uv).rgb;
    float m = tex2D(input, float2(uv.x, uv.y + 0.5)).g;
    float a = m * m;                       // the matte is stored gamma-encoded
    float3 lin = lerp(pic * pic, hourColor.rgb * hourColor.rgb, a);
    return float4(sqrt(lin), 1);
}
